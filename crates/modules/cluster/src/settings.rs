//! Stores the settings of all modules on all nodes (MODULE-12).

use std::io;
use std::sync::Arc;

use async_trait::async_trait;
use blcks_module::{BoxError, ModuleId, ModuleType, module_type_key};
use blcks_raft::{KeyValueStore, Node, WriteError};
use blcks_settings::{ModuleSettings, SettingValues, SettingsSource};

/// Followed by the key of the module. Nothing else may use these keys, because the values can be secret.
const PREFIX: &str = "settings/";

#[derive(Clone)]
pub struct SettingsStore(KeyValueStore);

impl SettingsStore {
    pub(crate) fn new(node: Arc<Node>) -> Self {
        Self(KeyValueStore::new(node))
    }

    /// Whether the replicated value of this key belongs to the settings.
    pub fn owns(key: &str) -> bool {
        key.starts_with(PREFIX)
    }

    /// The settings of a module by its key, as this node knows them.
    pub async fn read(
        &self,
        module: &str,
        description: &'static ModuleSettings,
    ) -> io::Result<SettingValues> {
        let stored = self.0.get(format!("{PREFIX}{module}")).await?;
        SettingValues::from_stored(description, stored.as_deref()).map_err(io::Error::other)
    }

    /// Replaces all settings of a module. Returns once a majority has stored them.
    pub async fn write(&self, module: &str, values: &SettingValues) -> Result<(), WriteError> {
        let key = format!("{PREFIX}{module}");
        self.0.set(key, values.to_stored()).await
    }

    /// Only the settings of one module, for this module itself.
    pub fn of(
        &self,
        module_type: ModuleType,
        id: ModuleId,
        description: &'static ModuleSettings,
    ) -> impl SettingsSource + use<> {
        OwnSettings {
            store: self.clone(),
            module: module_type_key(module_type, id),
            description,
        }
    }
}

struct OwnSettings {
    store: SettingsStore,
    module: String,
    description: &'static ModuleSettings,
}

#[async_trait]
impl SettingsSource for OwnSettings {
    async fn values(&self) -> Result<Option<SettingValues>, BoxError> {
        let values = self.store.read(&self.module, self.description).await?;
        Ok(values.is_on().then_some(values))
    }
}

#[cfg(test)]
mod tests {
    use std::time::Duration;

    use blcks_core::NodeHealth;
    use blcks_encryption::Secret;
    use blcks_encryption::envelope::StorageKey;
    use blcks_module::ControllerDataDirectory;
    use blcks_raft::{Member, PreSharedKey};
    use blcks_settings::{Setting, SettingType};
    use serde_json::json;
    use tempfile::TempDir;
    use tokio::time::sleep;

    use super::*;
    use crate::storage;

    static ON: Setting = Setting::new("on", "On", "", SettingType::Switch { default: false });
    static SETTINGS: ModuleSettings = ModuleSettings {
        description: "",
        switch: Some(&ON),
        settings: &[&ON],
    };

    #[tokio::test]
    async fn module_12_a_module_gets_only_its_own_settings() {
        let directory = TempDir::new().unwrap();
        let secret = Secret::new("0123456789abcdef".repeat(2)).unwrap();
        let directory = ControllerDataDirectory::new(directory.path());
        let storage = storage::open(&directory, &StorageKey::derive(&secret)).unwrap();
        let member = Member {
            node_id: "node".to_string(),
            address: None,
        };
        let key = PreSharedKey::derive(&secret);
        let node = Node::start(storage, key, member, true, NodeHealth::default()).await;
        let node = node.unwrap();
        let store = SettingsStore::new(node.clone());

        const FIRST: ModuleType = ModuleType::new("first");
        let own = store.of(FIRST, ModuleId::DEFAULT, &SETTINGS);
        let other = store.of(FIRST, ModuleId::new("other"), &SETTINGS);
        assert!(own.values().await.unwrap().is_none());
        let values = store.read("first", &SETTINGS).await.unwrap();
        let on = json!({ "on": true });
        let values = values.changed(on.as_object().unwrap()).unwrap();
        let mut attempts = 0;
        // There is no leader at first.
        while let Err(error) = store.write("first", &values).await {
            attempts += 1;
            assert!(attempts < 100, "{error}");
            sleep(Duration::from_millis(100)).await;
        }
        assert!(own.values().await.unwrap().unwrap().switch(&ON));
        assert!(other.values().await.unwrap().is_none());

        let pairs = KeyValueStore::new(node);
        let stored = pairs.get("settings/first".to_string());
        assert_eq!(stored.await.unwrap().unwrap(), on.to_string());
        assert!(SettingsStore::owns("settings/first") && !SettingsStore::owns("setting"));
    }
}
