//! Tells how much of its machine is in use, as part of the health of a node (MODULE-6).
//!
//! In a container, the memory and the CPU are the ones of the whole machine.

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

mod proc;

use std::path::PathBuf;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use blcks_core::storage::run_blocking;
use blcks_file_data::disk_space;
use blcks_module_api::{
    BoxError, ControllerDataDirectory, Health, HealthStatus, Module, ModuleId, Progress,
};
use serde::Serialize;
use tokio::time::sleep;

use self::proc::{CpuTime, cpu_time, memory};

pub const ID: ModuleId = ModuleId::new("system-metrics");

/// The CPU usage is the average of this time.
const CPU_INTERVAL: Duration = Duration::from_secs(5);

/// `None` if it is not known. The web app shows the units that the names end with.
#[derive(Debug, Default, Serialize)]
struct Metrics {
    /// Of all cores together. Only known after the first interval.
    cpu_usage_percent: Option<f64>,
    /// Where the data directory is.
    disk_free_bytes: Option<u64>,
    disk_total_bytes: Option<u64>,
    memory_used_bytes: Option<u64>,
    memory_total_bytes: Option<u64>,
    /// What could not be measured.
    error: Option<String>,
}

#[derive(Default)]
struct Cpu {
    last: Option<CpuTime>,
    usage_percent: Option<f64>,
}

pub struct SystemMetricsModule {
    data_directory: PathBuf,
    cpu: Mutex<Cpu>,
}

impl SystemMetricsModule {
    pub fn new(directory: &ControllerDataDirectory) -> Self {
        Self {
            data_directory: directory.path().to_path_buf(),
            cpu: Mutex::default(),
        }
    }

    fn measure_cpu(&self) {
        let current = cpu_time().ok();
        let mut cpu = self.cpu.lock().unwrap();
        cpu.usage_percent = match (&cpu.last, &current) {
            (Some(last), Some(current)) => current.usage_percent_since(last),
            _ => None,
        };
        cpu.last = current;
    }

    async fn metrics(&self) -> Metrics {
        let mut metrics = Metrics::default();
        let mut errors = Vec::new();
        let path = self.data_directory.clone();
        match run_blocking(move || Ok(disk_space(&path)?)).await {
            Ok(disk) => {
                metrics.disk_free_bytes = Some(disk.free);
                metrics.disk_total_bytes = Some(disk.total);
            }
            Err(error) => errors.push(format!("disk: {error}")),
        }
        match memory() {
            Ok(memory) => {
                metrics.memory_used_bytes = Some(memory.used);
                metrics.memory_total_bytes = Some(memory.total);
            }
            Err(error) => errors.push(format!("memory: {error}")),
        }
        match cpu_time() {
            Ok(_) => metrics.cpu_usage_percent = self.cpu.lock().unwrap().usage_percent,
            Err(error) => errors.push(format!("CPU: {error}")),
        }
        metrics.error = (!errors.is_empty()).then(|| errors.join(", "));
        metrics
    }
}

impl Module for SystemMetricsModule {
    fn id(&self) -> ModuleId {
        ID
    }

    fn name(&self) -> &'static str {
        "system metrics"
    }

    async fn pre_start(&self, _progress: Progress) -> Result<(), BoxError> {
        self.measure_cpu();
        Ok(())
    }

    async fn start(self: Arc<Self>) -> Result<(), BoxError> {
        loop {
            sleep(CPU_INTERVAL).await;
            self.measure_cpu();
        }
    }

    /// Only degraded if something can not be measured, never because of the measured values.
    async fn health(&self) -> Health {
        let metrics = self.metrics().await;
        let status = match metrics.error {
            None => HealthStatus::Healthy,
            Some(_) => HealthStatus::Degraded,
        };
        Health::new(status, metrics)
    }
}

#[cfg(test)]
mod tests {
    use tempfile::TempDir;

    use super::*;

    #[tokio::test]
    async fn module_6_reports_the_metrics_as_details() {
        let directory = TempDir::new().unwrap();
        let module = SystemMetricsModule::new(&ControllerDataDirectory::new(directory.path()));
        module.measure_cpu();
        // The kernel counts in steps of 10 ms.
        sleep(Duration::from_millis(200)).await;
        module.measure_cpu();

        let health = module.health().await;
        assert_eq!(health.status, HealthStatus::Healthy);
        let value = |name: &str| health.details[name].as_f64().unwrap();
        assert!((0.0..=100.0).contains(&value("cpu_usage_percent")));
        assert!(value("disk_total_bytes") > 0.0);
        assert!(value("disk_free_bytes") <= value("disk_total_bytes"));
        assert!(value("memory_used_bytes") > 0.0);
        assert!(value("memory_used_bytes") <= value("memory_total_bytes"));
    }

    #[tokio::test]
    async fn is_degraded_if_something_can_not_be_measured() {
        let directory = TempDir::new().unwrap();
        let missing = directory.path().join("missing");
        let module = SystemMetricsModule::new(&ControllerDataDirectory::new(missing));
        let health = module.health().await;
        assert_eq!(health.status, HealthStatus::Degraded);
        assert!(
            health.details["error"]
                .as_str()
                .unwrap()
                .starts_with("disk: ")
        );
        assert!(health.details["disk_free_bytes"].is_null());
        assert!(health.details["memory_total_bytes"].is_u64());
    }
}
