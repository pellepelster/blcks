//! Stores the settings of all modules on all nodes (MODULE-12).

use std::io;
use std::sync::Arc;

use async_trait::async_trait;
use blcks_module::{BoxError, ModuleId, ModuleType, module_type_key};
use blcks_raft::{KeyValueStore, Node, WriteError};
use blcks_settings::{AllSettings, SettingValues, SettingsSource};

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
    pub async fn read(&self, module: &str, description: AllSettings) -> io::Result<StoredSettings> {
        let stored = self.0.get(format!("{PREFIX}{module}")).await?;
        let values = SettingValues::from_stored(description, stored.as_deref());
        let values = values.map_err(io::Error::other)?;
        Ok(StoredSettings { values, stored })
    }

    /// Replaces all settings of a module. Returns once a majority has stored them. Fails with
    /// `WriteError::Changed` if `old` are not the current ones, so that no other change gets lost.
    pub async fn write(
        &self,
        module: &str,
        old: StoredSettings,
        new: &SettingValues,
    ) -> Result<(), WriteError> {
        let key = format!("{PREFIX}{module}");
        self.0.replace(key, old.stored, new.to_stored()).await
    }

    /// Only the settings of one module, for this module itself.
    pub fn of(
        &self,
        module_type: ModuleType,
        id: ModuleId,
        description: AllSettings,
    ) -> impl SettingsSource + use<> {
        OwnSettings {
            store: self.clone(),
            module: module_type_key(module_type, id),
            description,
        }
    }
}

/// Settings that were read, which are needed to replace them.
#[derive(Clone)]
pub struct StoredSettings {
    pub values: SettingValues,
    stored: Option<String>,
}

struct OwnSettings {
    store: SettingsStore,
    module: String,
    description: AllSettings,
}

#[async_trait]
impl SettingsSource for OwnSettings {
    async fn values(&self) -> Result<Option<SettingValues>, BoxError> {
        let values = self
            .store
            .read(&self.module, self.description)
            .await?
            .values;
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
    use blcks_settings::EnabledSetting;
    use serde_json::json;
    use tempfile::TempDir;
    use tokio::time::sleep;

    use super::*;
    use crate::storage;

    static SETTINGS: AllSettings = AllSettings {
        enabled: Some(&EnabledSetting::new("On", "", false)),
        settings: None,
    };

    #[tokio::test]
    async fn module_12_module_14_a_module_gets_only_its_own_settings() {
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
        let own = store.of(FIRST, ModuleId::DEFAULT, SETTINGS);
        let other = store.of(FIRST, ModuleId::new("other"), SETTINGS);
        assert!(own.values().await.unwrap().is_none());
        let old = store.read("first", SETTINGS).await.unwrap();
        let on = json!({ "enabled": true });
        let values = old.values.changed(on.as_object().unwrap()).unwrap();
        let mut attempts = 0;
        // There is no leader at first.
        while let Err(error) = store.write("first", old.clone(), &values).await {
            attempts += 1;
            assert!(attempts < 100, "{error}");
            sleep(Duration::from_millis(100)).await;
        }
        assert!(own.values().await.unwrap().unwrap().is_on());
        assert!(other.values().await.unwrap().is_none());

        // Somebody else was faster.
        let written = store.write("first", old, &values).await;
        assert!(matches!(written, Err(WriteError::Changed)));

        let pairs = KeyValueStore::new(node);
        let stored = pairs.get("settings/first".to_string());
        assert_eq!(stored.await.unwrap().unwrap(), on.to_string());
        assert!(SettingsStore::owns("settings/first") && !SettingsStore::owns("setting"));
    }
}
