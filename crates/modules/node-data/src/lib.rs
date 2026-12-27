//! Manages the data directory of the node, and tells how much space it uses as part of the health
//! (MODULE-6).

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

use std::io;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use async_trait::async_trait;
use blcks_core::storage::run_blocking;
use blcks_file_data::{DataDirectory, Usage};
use blcks_module::{BoxError, ControllerDataDirectory, Health, HealthStatus, Module, ModuleType};
use schemars::{JsonSchema, Schema, SchemaGenerator};
use serde::Serialize;
use tokio::time::sleep;

const TYPE: ModuleType = ModuleType::new("node-data");

/// Not done for each check of the health, because it takes some time if there are many files.
const COUNT_INTERVAL: Duration = Duration::from_secs(30);

// The web app shows the units that the names end with.
/// Null if it is not known (yet).
#[derive(Debug, Default, Serialize, JsonSchema)]
#[schemars(rename = "NodeDataDetails")]
struct Details {
    /// In the data directory and all directories below it.
    files: Option<u64>,
    /// What these files take up on the disk.
    used_bytes: Option<u64>,
    /// Left on the file system of the data directory.
    free_bytes: Option<u64>,
    /// What could not be measured.
    error: Option<String>,
}

pub struct NodeDataModule {
    directory: Arc<DataDirectory>,
    /// The last result, `None` before the first one.
    usage: Mutex<Option<Result<Usage, String>>>,
}

impl NodeDataModule {
    /// Creates the data directory if it is missing. Has to be called before anything else uses it.
    pub fn open(directory: &ControllerDataDirectory) -> io::Result<Self> {
        Ok(Self {
            directory: Arc::new(DataDirectory::open(directory.path())?),
            usage: Mutex::default(),
        })
    }

    /// Includes the files of other modules, but never opens them (MODULE-5).
    async fn count(&self) {
        let directory = self.directory.clone();
        let usage = run_blocking(move || Ok(directory.usage()?)).await;
        let usage = usage.map_err(|error| format!("could not count the files: {error}"));
        *self.usage.lock().unwrap() = Some(usage);
    }
}

#[async_trait]
impl Module for NodeDataModule {
    fn module_type(&self) -> ModuleType {
        TYPE
    }

    fn name(&self) -> &'static str {
        "node data"
    }

    async fn start(self: Arc<Self>) -> Result<(), BoxError> {
        loop {
            self.count().await;
            sleep(COUNT_INTERVAL).await;
        }
    }

    /// Only degraded if something can not be measured, never because of the measured values.
    async fn health(&self) -> Health {
        let mut details = Details::default();
        let mut errors = Vec::new();
        match &*self.usage.lock().unwrap() {
            Some(Ok(usage)) => {
                details.files = Some(usage.files);
                details.used_bytes = Some(usage.bytes);
            }
            Some(Err(error)) => errors.push(error.clone()),
            None => {}
        }
        let directory = self.directory.clone();
        match run_blocking(move || Ok(directory.free_space()?)).await {
            Ok(free) => details.free_bytes = Some(free),
            Err(error) => errors.push(format!("could not get the free space: {error}")),
        }
        let status = if errors.is_empty() {
            HealthStatus::Healthy
        } else {
            details.error = Some(errors.join(", "));
            HealthStatus::Degraded
        };
        Health::new(status, details)
    }

    fn details_schema(&self, generator: &mut SchemaGenerator) -> Schema {
        generator.subschema_for::<Details>()
    }
}

#[cfg(test)]
mod tests {
    use std::fs;

    use tempfile::TempDir;

    use super::*;

    #[tokio::test]
    async fn module_6_reports_the_usage_as_details() {
        let root = TempDir::new().unwrap();
        let path = root.path().join("data");
        let module = NodeDataModule::open(&ControllerDataDirectory::new(&path)).unwrap();
        // Nothing is wrong before the files are counted.
        let health = module.health().await;
        assert_eq!(health.status, HealthStatus::Healthy);
        assert!(health.details["files"].is_null());

        fs::write(path.join("a"), "content").unwrap();
        module.count().await;
        let health = module.health().await;
        assert_eq!(health.status, HealthStatus::Healthy);
        assert_eq!(health.details["files"], 1);
        assert!(health.details["used_bytes"].is_u64());
        assert!(health.details["free_bytes"].as_u64().unwrap() > 0);
    }

    #[tokio::test]
    async fn is_degraded_if_the_directory_is_gone() {
        let root = TempDir::new().unwrap();
        let path = root.path().join("data");
        let module = NodeDataModule::open(&ControllerDataDirectory::new(&path)).unwrap();
        fs::remove_dir(&path).unwrap();
        module.count().await;
        let health = module.health().await;
        assert_eq!(health.status, HealthStatus::Degraded);
        let error = health.details["error"].as_str().unwrap();
        assert!(
            error.contains("count the files") && error.contains("free space"),
            "{error}"
        );
        assert!(health.details["files"].is_null());
    }
}
