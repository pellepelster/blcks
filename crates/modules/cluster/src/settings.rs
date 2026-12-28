//! Stores the settings of all modules on all nodes (MODULE-6, SETTINGS-1).

use std::collections::BTreeMap;
use std::io;
use std::sync::Arc;
use std::time::Duration;

use async_trait::async_trait;
use blcks_module::{BoxError, ModuleId, ModuleType};
use blcks_raft::{KeyValueStore, Node, WriteError};
use blcks_settings::{EnabledSetting, SettingChanges, SettingName, Settings, SettingsSource};
use serde_json::{Map, Value};
use tokio::time::sleep;

/// Everything that is replicated for modules. The API must not show these keys, because the values can be
/// secret.
const PREFIX: &str = "modules/";
/// Where older versions stored all settings of a module. Can still have secrets.
const OLD_PREFIX: &str = "settings/";

/// How often a change is tried if others change the same settings. Together, this is longer than a node
/// usually lags behind the leader.
const MAX_ATTEMPTS: usize = 10;
const RETRY_DELAY: Duration = Duration::from_millis(100);

/// Reads the values as this node knows them, which can lag behind the leader. A change returns once a
/// majority has stored it.
#[derive(Clone)]
pub struct SettingsStore(KeyValueStore);

/// Why new settings were not saved.
#[derive(Debug, thiserror::Error)]
pub enum SaveError {
    #[error(transparent)]
    NotSaved(WriteError),
    #[error("a part of the settings was saved, but not the rest: {0}")]
    PartlySaved(WriteError),
}

impl SettingsStore {
    pub(crate) fn new(node: Arc<Node>) -> Self {
        Self(KeyValueStore::new(node))
    }

    /// Whether the replicated value of this key belongs to a module.
    pub fn owns(key: &str) -> bool {
        key.starts_with(PREFIX) || key.starts_with(OLD_PREFIX)
    }

    /// The value of a setting that is stored on its own, `None` for the default.
    pub async fn get(
        &self,
        module_type: ModuleType,
        id: ModuleId,
        name: &SettingName,
    ) -> io::Result<Option<Value>> {
        let stored = self.0.get(key_of_one(module_type, id, name)).await?;
        stored.map(|stored| parse(&stored)).transpose()
    }

    /// Changes a setting that is stored on its own.
    pub async fn set(
        &self,
        module_type: ModuleType,
        id: ModuleId,
        name: &SettingName,
        value: Option<Value>,
    ) -> Result<(), WriteError> {
        let key = key_of_one(module_type, id, name);
        match value {
            Some(value) => self.0.set(key, value.to_string()).await,
            None => self.0.delete(key).await,
        }
    }

    /// The values of settings that are stored together as one object, without the ones that have their
    /// default.
    pub async fn get_object(
        &self,
        module_type: ModuleType,
        id: ModuleId,
    ) -> io::Result<BTreeMap<SettingName, Value>> {
        let (_, object) = self.object(key_of_object(module_type, id)).await?;
        let values = object.into_iter();
        // Another version can have other names.
        Ok(values
            .filter_map(|(name, value)| Some((SettingName::parse(&name)?, value)))
            .collect())
    }

    /// Changes settings that are stored together as one object, all of them or none. The others
    /// stay the same, also if somebody else changes them at the same time.
    pub async fn set_object(
        &self,
        module_type: ModuleType,
        id: ModuleId,
        changes: &SettingChanges,
    ) -> Result<(), WriteError> {
        if changes.is_empty() {
            return Ok(());
        }
        let key = key_of_object(module_type, id);
        let mut attempts = 1;
        loop {
            let (stored, mut object) = (self.object(key.clone()).await)
                .map_err(|error| WriteError::Failed(error.to_string()))?;
            for (name, value) in changes {
                match value {
                    Some(value) => object.insert(name.to_string(), value.clone()),
                    None => object.remove(name.as_str()),
                };
            }
            // Also if nothing is different, because this node possibly does not know the last change.
            let object = Value::Object(object).to_string();
            match self.0.replace(key.clone(), stored, object).await {
                Err(WriteError::Changed) if attempts < MAX_ATTEMPTS => {
                    attempts += 1;
                    sleep(RETRY_DELAY).await;
                }
                result => return result,
            }
        }
    }

    /// All settings of a module.
    pub async fn get_settings(
        &self,
        module_type: ModuleType,
        id: ModuleId,
    ) -> io::Result<Settings> {
        let mut values = self.get_object(module_type, id).await?;
        let enabled = self.get(module_type, id, &EnabledSetting::NAME).await?;
        values.extend(enabled.map(|enabled| (EnabledSetting::NAME, enabled)));
        Ok(Settings::new(values))
    }

    /// Changes some settings of a module. It is only on while it has all that it needs, also if only a part
    /// can be saved. Without `enabled`, it is always on.
    pub async fn set_settings(
        &self,
        module_type: ModuleType,
        id: ModuleId,
        enabled: Option<&EnabledSetting>,
        changes: &SettingChanges,
    ) -> Result<(), SaveError> {
        use SaveError::{NotSaved, PartlySaved};
        let mut others = changes.clone();
        let name = EnabledSetting::NAME;
        if let Some(value) = others.remove(&name) {
            let stored = value.iter().map(|value| (name.clone(), value.clone()));
            let changed = Settings::new(stored.collect());
            let on = enabled.is_none_or(|enabled| changed.is_on(enabled));
            let set_enabled = self.set(module_type, id, &name, value);
            let set_others = self.set_object(module_type, id, &others);
            if on {
                set_others.await.map_err(NotSaved)?;
                let saved = set_enabled.await;
                saved.map_err(if others.is_empty() {
                    NotSaved
                } else {
                    PartlySaved
                })?;
            } else {
                set_enabled.await.map_err(NotSaved)?;
                set_others.await.map_err(PartlySaved)?;
            }
        } else {
            let saved = self.set_object(module_type, id, &others).await;
            saved.map_err(NotSaved)?;
        }
        self.forget_old(module_type).await;
        Ok(())
    }

    /// Deletes what older versions stored. The new settings are already saved, so the next change tries it
    /// again if this fails.
    async fn forget_old(&self, module_type: ModuleType) {
        let key = format!("{OLD_PREFIX}{module_type}");
        if let Ok(Some(_)) = self.0.get(key.clone()).await {
            let _ = self.0.delete(key).await;
        }
    }

    /// Only the settings of one module, for this module itself.
    pub fn of(
        &self,
        module_type: ModuleType,
        id: ModuleId,
        enabled: Option<&'static EnabledSetting>,
    ) -> impl SettingsSource + use<> {
        OwnSettings {
            store: self.clone(),
            module_type,
            id,
            enabled,
        }
    }

    /// The settings that are stored together, as text and parsed.
    async fn object(&self, key: String) -> io::Result<(Option<String>, Map<String, Value>)> {
        let stored = self.0.get(key).await?;
        let object = stored.as_deref().map(parse).transpose()?;
        Ok((stored, object.unwrap_or_default()))
    }
}

/// Where the settings of a module are stored together, like its directory (SETTINGS-1).
fn key_of_object(module_type: ModuleType, id: ModuleId) -> String {
    format!("{PREFIX}{module_type}/{id}")
}

/// Where a setting is stored on its own.
fn key_of_one(module_type: ModuleType, id: ModuleId, name: &SettingName) -> String {
    format!("{}/{name}", key_of_object(module_type, id))
}

fn parse<T: serde::de::DeserializeOwned>(stored: &str) -> io::Result<T> {
    // The error would contain a part of the values.
    serde_json::from_str(stored).map_err(|_| io::Error::other("the stored settings are damaged"))
}

struct OwnSettings {
    store: SettingsStore,
    module_type: ModuleType,
    id: ModuleId,
    /// `None` if the module is always on.
    enabled: Option<&'static EnabledSetting>,
}

#[async_trait]
impl SettingsSource for OwnSettings {
    async fn settings(&self) -> Result<Option<Settings>, BoxError> {
        let settings = self.store.get_settings(self.module_type, self.id).await?;
        let is_on = self.enabled.is_none_or(|enabled| settings.is_on(enabled));
        Ok(is_on.then_some(settings))
    }

    async fn is_on(&self) -> Result<bool, BoxError> {
        let Some(enabled) = self.enabled else {
            return Ok(true);
        };
        let name = EnabledSetting::NAME;
        let value = self.store.get(self.module_type, self.id, &name).await?;
        let stored = value.map(|value| (name, value)).into_iter().collect();
        Ok(Settings::new(stored).is_on(enabled))
    }
}

#[cfg(test)]
mod tests {
    use blcks_core::NodeHealth;
    use blcks_encryption::Secret;
    use blcks_encryption::envelope::StorageKey;
    use blcks_module::ControllerDataDirectory;
    use blcks_raft::{Member, PreSharedKey};
    use blcks_settings::{Setting, SettingType, accept};
    use serde_json::json;
    use tempfile::TempDir;

    use super::*;
    use crate::storage;

    const FIRST: ModuleType = ModuleType::new("first");
    const SECOND: ModuleType = ModuleType::new("second");
    const OTHER: ModuleId = ModuleId::new("other");
    static KEY: Setting = text("key");
    static NAME: Setting = text("name");
    static ON: EnabledSetting = EnabledSetting::new("On", "", false);

    const fn text(name: &'static str) -> Setting {
        let setting_type = SettingType::Text {
            default: "",
            max_length: 10,
            secret: false,
        };
        Setting::new(name, "", "", setting_type)
    }

    async fn start(directory: &TempDir) -> (SettingsStore, KeyValueStore) {
        let secret = Secret::new("0123456789abcdef".repeat(2)).unwrap();
        let directory = ControllerDataDirectory::new(directory.path());
        let storage = storage::open(&directory, &StorageKey::derive(&secret)).unwrap();
        let member = Member {
            node_id: "node".to_string(),
            address: None,
        };
        let key = PreSharedKey::derive(&secret);
        let node = Node::start(storage, key, member, true, NodeHealth::default()).await;
        let store = SettingsStore::new(node.unwrap());
        let mut attempts = 0;
        // There is no leader at first.
        while let Err(error) = store.0.set("a".to_string(), String::new()).await {
            attempts += 1;
            assert!(attempts < 100, "{error}");
            sleep(Duration::from_millis(100)).await;
        }
        let pairs = store.0.clone();
        (store, pairs)
    }

    fn changes(values: Value) -> SettingChanges {
        accept(&[ON.setting(), &KEY, &NAME], values.as_object().unwrap()).unwrap()
    }

    async fn save(store: &SettingsStore, id: ModuleId, values: Value) -> Result<(), SaveError> {
        let changes = changes(values);
        store.set_settings(FIRST, id, Some(&ON), &changes).await
    }

    #[tokio::test]
    async fn settings_1_module_6_module_8_a_module_gets_only_its_own_settings() {
        let directory = TempDir::new().unwrap();
        let (store, pairs) = start(&directory).await;
        let get = async |key: &str| pairs.get(key.to_string()).await.unwrap();
        let own = store.of(FIRST, ModuleId::DEFAULT, Some(&ON));
        assert!(own.settings().await.unwrap().is_none() && !own.is_on().await.unwrap());

        let values = json!({ "enabled": true, "key": "k", "name": "n" });
        save(&store, ModuleId::DEFAULT, values).await.unwrap();
        assert!(own.is_on().await.unwrap());
        let settings = own.settings().await.unwrap().unwrap();
        assert_eq!(
            (settings.text(&KEY), settings.text(&NAME)),
            ("k".into(), "n".into())
        );
        let object = json!({ "key": "k", "name": "n" }).to_string();
        assert_eq!(get("modules/first/default").await.unwrap(), object);
        assert_eq!(get("modules/first/default/enabled").await.unwrap(), "true");
        for (module_type, id) in [(FIRST, OTHER), (SECOND, ModuleId::DEFAULT), (SECOND, OTHER)] {
            assert!(!store.of(module_type, id, Some(&ON)).is_on().await.unwrap());
            let all = store.get_object(module_type, id).await.unwrap();
            assert!(all.is_empty());
        }

        save(&store, OTHER, json!({ "enabled": true, "key": "o" }))
            .await
            .unwrap();
        let object = json!({ "key": "o" }).to_string();
        assert_eq!(get("modules/first/other").await.unwrap(), object);
        assert_eq!(get("modules/first/other/enabled").await.unwrap(), "true");

        // The default is not stored.
        let values = json!({ "enabled": false, "key": "" });
        save(&store, ModuleId::DEFAULT, values).await.unwrap();
        let object = json!({ "name": "n" }).to_string();
        assert_eq!(get("modules/first/default").await.unwrap(), object);
        assert_eq!(get("modules/first/default/enabled").await, None);
        assert!(store.of(FIRST, OTHER, Some(&ON)).is_on().await.unwrap());

        for key in ["modules/first/default", "modules/first/other/enabled"] {
            assert!(SettingsStore::owns(key));
        }
        assert!(SettingsStore::owns("settings/first") && !SettingsStore::owns("module"));
    }

    #[tokio::test]
    async fn keeps_what_only_other_versions_know() {
        let directory = TempDir::new().unwrap();
        let (store, pairs) = start(&directory).await;
        let old = json!({ "key": "k", "new": 1, "not valid": 1 });
        let key = || "modules/first/default".to_string();
        pairs.set(key(), old.to_string()).await.unwrap();
        save(&store, ModuleId::DEFAULT, json!({ "name": "n" }))
            .await
            .unwrap();
        let expected = json!({ "key": "k", "name": "n", "new": 1, "not valid": 1 });
        let stored = pairs.get(key()).await.unwrap().unwrap();
        assert_eq!(serde_json::from_str::<Value>(&stored).unwrap(), expected);
    }

    /// The value of an older version has secrets that nothing uses any more.
    #[tokio::test]
    async fn the_first_save_deletes_what_older_versions_stored() {
        let directory = TempDir::new().unwrap();
        let (store, pairs) = start(&directory).await;
        for key in ["settings/first", "settings/second"] {
            let old = json!({ "enabled": true, "key": "k" }).to_string();
            pairs.set(key.to_string(), old).await.unwrap();
        }
        let settings = store.get_settings(FIRST, ModuleId::DEFAULT).await.unwrap();
        assert!(!settings.is_on(&ON) && settings.text(&KEY).is_empty());

        save(&store, ModuleId::DEFAULT, json!({ "key": "new" }))
            .await
            .unwrap();
        let get = async |key: &str| pairs.get(key.to_string()).await.unwrap();
        assert_eq!(get("settings/first").await, None);
        assert!(get("settings/second").await.is_some());
    }

    /// The object of one module and the individual setting of another one never have the same key.
    #[tokio::test]
    async fn settings_1_a_module_can_have_the_id_of_a_setting() {
        let directory = TempDir::new().unwrap();
        let (store, _) = start(&directory).await;
        let enabled = ModuleId::new("enabled");
        save(&store, enabled, json!({ "key": "k" })).await.unwrap();
        save(&store, ModuleId::DEFAULT, json!({ "enabled": true }))
            .await
            .unwrap();
        let settings = store.get_settings(FIRST, enabled).await.unwrap();
        assert!(!settings.is_on(&ON) && settings.text(&KEY) == "k");
    }

    #[tokio::test]
    async fn module_6_changes_of_an_object_at_the_same_time_do_not_get_lost() {
        let directory = TempDir::new().unwrap();
        let (store, _) = start(&directory).await;
        for round in 0..20 {
            let (key, name) = (format!("k-{round}"), format!("n-{round}"));
            let first = changes(json!({ "key": key }));
            let second = changes(json!({ "name": name }));
            let both = tokio::join!(
                store.set_object(FIRST, ModuleId::DEFAULT, &first),
                store.set_object(FIRST, ModuleId::DEFAULT, &second)
            );
            assert!(both.0.is_ok() && both.1.is_ok());
            let stored = store.get_settings(FIRST, ModuleId::DEFAULT).await.unwrap();
            assert_eq!((stored.text(&KEY), stored.text(&NAME)), (key, name));
        }
    }

    #[tokio::test]
    async fn module_8_a_module_is_not_on_if_only_a_part_is_saved() {
        let directory = TempDir::new().unwrap();
        let (store, pairs) = start(&directory).await;
        let is_on = async || {
            let own = store.of(FIRST, ModuleId::DEFAULT, Some(&ON));
            own.is_on().await.unwrap()
        };
        let save = async |values| save(&store, ModuleId::DEFAULT, values).await;
        // The other settings can not be changed.
        let damaged = pairs.set("modules/first/default".to_string(), "private".to_string());
        damaged.await.unwrap();
        let error = save(json!({ "enabled": true, "key": "k" }))
            .await
            .unwrap_err();
        assert!(matches!(error, SaveError::NotSaved(_)), "{error}");
        assert!(!error.to_string().contains("private"));
        assert!(!is_on().await);

        save(json!({ "enabled": true })).await.unwrap();
        assert!(is_on().await);
        let error = save(json!({ "enabled": false, "key": "k" }))
            .await
            .unwrap_err();
        assert!(matches!(error, SaveError::PartlySaved(_)), "{error}");
        assert!(!is_on().await);
        let error = save(json!({ "key": "k" })).await.unwrap_err();
        assert!(matches!(error, SaveError::NotSaved(_)), "{error}");
    }
}
