//! Stores the admin settings of one module on all nodes (MODULE-6, SETTINGS-1).

use std::collections::BTreeMap;
use std::io;

use async_trait::async_trait;
use blcks_module::{BoxError, EnabledSetting, ModuleId, ModuleType, SettingsSource};
use blcks_module_cluster::keys::{PREFIX, key_of};
use blcks_raft::{KeyValueStore, WriteError};
use blcks_settings::{SettingChanges, SettingName, Settings};
use serde_json::Value;

use crate::store::{SettingsStore, unless_damaged};

/// Where older versions stored all settings of a module. Can still have secrets.
const OLD_PREFIX: &str = "settings/";

/// The settings of one module, and no others. Reads the values as this node knows them, which can lag behind
/// the leader. A change returns once a majority has stored it.
pub struct ModuleSettingsStore {
    store: SettingsStore,
    /// Where the settings are stored, like the directory of the module (SETTINGS-1).
    key: String,
    /// Where older versions stored them.
    old_key: String,
    /// `None` if the module is always on.
    enabled: Option<&'static EnabledSetting>,
    /// Replaces the stored values, `None` for the default.
    from_file: SettingChanges,
}

/// Why new settings were not saved.
#[derive(Debug, thiserror::Error)]
pub enum SaveError {
    #[error(transparent)]
    NotSaved(WriteError),
    #[error("a part of the settings was saved, but not the rest: {0}")]
    PartlySaved(WriteError),
}

impl ModuleSettingsStore {
    pub(crate) fn new(
        store: KeyValueStore,
        module_type: ModuleType,
        id: ModuleId,
        enabled: Option<&'static EnabledSetting>,
    ) -> Self {
        Self {
            store: SettingsStore::new(store),
            key: key_of(module_type, id),
            old_key: format!("{OLD_PREFIX}{module_type}"),
            enabled,
            from_file: SettingChanges::new(),
        }
    }

    /// Uses the values of the config file in place of the stored ones. They are never stored
    /// (SETTINGS-3).
    #[must_use]
    pub(crate) fn with_file(mut self, from_file: SettingChanges) -> Self {
        self.from_file = from_file;
        self
    }

    /// Whether the config file of this node has the value of this setting. Then it can not be changed.
    pub fn is_from_file(&self, name: &SettingName) -> bool {
        self.from_file.contains_key(name)
    }

    /// Whether the replicated value of this key belongs to a module.
    pub fn owns(key: &str) -> bool {
        key.starts_with(PREFIX) || key.starts_with(OLD_PREFIX)
    }

    /// All settings, also while the module is turned off.
    pub async fn get(&self) -> io::Result<Settings> {
        let values = self.store.get_object(&self.key).await?;
        let enabled = self.store.get(&self.key, &EnabledSetting::NAME).await?;
        Ok(self.settings_with(values, enabled))
    }

    /// The same, but damaged settings have their defaults, so that an administrator can save them again. Only
    /// to show and change them: a module must not run with them.
    pub async fn get_to_change(&self) -> io::Result<Settings> {
        let values = unless_damaged(self.store.get_object(&self.key).await)?;
        let enabled = self.store.get(&self.key, &EnabledSetting::NAME).await;
        Ok(self.settings_with(values, unless_damaged(enabled)?))
    }

    fn settings_with(
        &self,
        mut values: BTreeMap<SettingName, Value>,
        enabled: Option<Value>,
    ) -> Settings {
        values.extend(enabled.map(|enabled| (EnabledSetting::NAME, enabled)));
        Settings::new(values).with(&self.from_file)
    }

    /// Changes some settings. The module is only on while it has all that it needs, also if only a part can
    /// be saved.
    pub async fn set(&self, changes: &SettingChanges) -> Result<(), SaveError> {
        use SaveError::{NotSaved, PartlySaved};
        let mut others = changes.clone();
        let name = EnabledSetting::NAME;
        if let Some(value) = others.remove(&name) {
            let stored = value.iter().map(|value| (name.clone(), value.clone()));
            let on = self.is_on_with(&Settings::new(stored.collect()));
            let set_enabled = self.store.set(&self.key, &name, value);
            let set_others = self.store.set_object(&self.key, &others);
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
            let saved = self.store.set_object(&self.key, &others).await;
            saved.map_err(NotSaved)?;
        }
        // The new settings are already saved, so the next change tries it again if this fails.
        let _ = self.store.delete_object(&self.old_key).await;
        Ok(())
    }

    fn is_on_with(&self, settings: &Settings) -> bool {
        self.enabled.is_none_or(|enabled| enabled.is_on(settings))
    }
}

/// Lets a module read its settings, but not change them.
#[async_trait]
impl SettingsSource for ModuleSettingsStore {
    async fn settings(&self) -> Result<Option<Settings>, BoxError> {
        let settings = self.get().await?;
        Ok(self.is_on_with(&settings).then_some(settings))
    }

    async fn is_on(&self) -> Result<bool, BoxError> {
        if self.enabled.is_none() {
            return Ok(true);
        }
        let name = EnabledSetting::NAME;
        let value = self.store.get(&self.key, &name).await?;
        let stored = value.map(|value| (name, value)).into_iter().collect();
        let settings = Settings::new(stored).with(&self.from_file);
        Ok(self.is_on_with(&settings))
    }
}

#[cfg(test)]
mod tests {
    use std::sync::atomic::Ordering;

    use blcks_settings::{Setting, SettingType, accept};
    use serde_json::{Value, json};
    use tempfile::TempDir;

    use super::*;
    use crate::tests::start;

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

    fn of(pairs: &KeyValueStore, module_type: ModuleType, id: ModuleId) -> ModuleSettingsStore {
        ModuleSettingsStore::new(pairs.clone(), module_type, id, Some(&ON))
    }

    fn changes(values: Value) -> SettingChanges {
        accept(&[ON.setting(), &KEY, &NAME], values.as_object().unwrap()).unwrap()
    }

    async fn save(store: &ModuleSettingsStore, values: Value) -> Result<(), SaveError> {
        store.set(&changes(values)).await
    }

    #[tokio::test]
    async fn settings_1_module_6_module_8_a_module_gets_only_its_own_settings() {
        let directory = TempDir::new().unwrap();
        let pairs = start(&directory).await;
        let get = async |key: &str| pairs.get(key.to_string()).await.unwrap();
        let own = of(&pairs, FIRST, ModuleId::DEFAULT);
        assert!(own.settings().await.unwrap().is_none() && !own.is_on().await.unwrap());

        let values = json!({ "enabled": true, "key": "k", "name": "n" });
        save(&own, values).await.unwrap();
        assert!(own.is_on().await.unwrap());
        let settings = own.settings().await.unwrap().unwrap();
        assert_eq!(settings.text(&KEY) + &settings.text(&NAME), "kn");
        let object = json!({ "key": "k", "name": "n" }).to_string();
        assert_eq!(get("modules/first/default").await.unwrap(), object);
        assert_eq!(get("modules/first/default/enabled").await.unwrap(), "true");
        for (module_type, id) in [(FIRST, OTHER), (SECOND, ModuleId::DEFAULT), (SECOND, OTHER)] {
            let other = of(&pairs, module_type, id);
            assert!(!other.is_on().await.unwrap());
            assert!(other.get().await.unwrap().text(&KEY).is_empty());
        }

        let other = of(&pairs, FIRST, OTHER);
        let values = json!({ "enabled": true, "key": "o" });
        save(&other, values).await.unwrap();
        let object = json!({ "key": "o" }).to_string();
        assert_eq!(get("modules/first/other").await.unwrap(), object);
        assert_eq!(get("modules/first/other/enabled").await.unwrap(), "true");

        // The default is not stored.
        let values = json!({ "enabled": false, "key": "" });
        save(&own, values).await.unwrap();
        let object = json!({ "name": "n" }).to_string();
        assert_eq!(get("modules/first/default").await.unwrap(), object);
        assert_eq!(get("modules/first/default/enabled").await, None);
        // An administrator still sees them, but the module does not.
        assert_eq!(own.get().await.unwrap().text(&NAME), "n");
        assert!(own.settings().await.unwrap().is_none());
        assert!(other.is_on().await.unwrap());

        for key in ["modules/first/default", "modules/first/other/enabled"] {
            assert!(ModuleSettingsStore::owns(key));
        }
        assert!(ModuleSettingsStore::owns("settings/first"));
        assert!(!ModuleSettingsStore::owns("module"));
    }

    #[tokio::test]
    async fn module_8_a_module_without_an_off_switch_is_on() {
        let directory = TempDir::new().unwrap();
        let pairs = start(&directory).await;
        let store = ModuleSettingsStore::new(pairs, FIRST, ModuleId::DEFAULT, None);
        assert!(store.is_on().await.unwrap() && store.settings().await.unwrap().is_some());
        save(&store, json!({ "key": "k" })).await.unwrap();
        let settings = store.settings().await.unwrap().unwrap();
        assert_eq!(settings.text(&KEY), "k");
    }

    #[tokio::test]
    async fn settings_3_the_file_replaces_stored_values_and_is_never_stored() {
        let directory = TempDir::new().unwrap();
        let pairs = start(&directory).await;
        let without = of(&pairs, FIRST, ModuleId::DEFAULT);
        save(&without, json!({ "key": "k", "name": "n" }))
            .await
            .unwrap();
        // Also the default replaces a stored value.
        let from_file = changes(json!({ "enabled": true, "key": "" }));
        let store = of(&pairs, FIRST, ModuleId::DEFAULT).with_file(from_file);
        assert!(store.is_on().await.unwrap());
        let settings = store.settings().await.unwrap().unwrap();
        assert!(settings.text(&KEY).is_empty() && settings.text(&NAME) == "n");
        assert!(store.is_from_file(KEY.name()) && store.is_from_file(&EnabledSetting::NAME));
        assert!(!store.is_from_file(NAME.name()));

        // The others can still be changed.
        save(&store, json!({ "name": "new" })).await.unwrap();
        // Without the file, the stored values are used again.
        let settings = without.get().await.unwrap();
        assert!(!without.is_on().await.unwrap());
        assert_eq!(settings.text(&KEY) + &settings.text(&NAME), "knew");

        save(&without, json!({ "enabled": true })).await.unwrap();
        let off = changes(json!({ "enabled": false }));
        let store = of(&pairs, FIRST, ModuleId::DEFAULT).with_file(off);
        assert!(!store.is_on().await.unwrap() && store.settings().await.unwrap().is_none());
    }

    /// The value of an older version has secrets that nothing uses any more.
    #[tokio::test]
    async fn the_first_save_deletes_what_older_versions_stored() {
        let directory = TempDir::new().unwrap();
        let pairs = start(&directory).await;
        for key in ["settings/first", "settings/second"] {
            let old = json!({ "enabled": true, "key": "k" }).to_string();
            pairs.set(key.to_string(), old).await.unwrap();
        }
        let store = of(&pairs, FIRST, ModuleId::DEFAULT);
        let settings = store.get().await.unwrap();
        assert!(!ON.is_on(&settings) && settings.text(&KEY).is_empty());

        save(&store, json!({ "key": "new" })).await.unwrap();
        let get = async |key: &str| pairs.get(key.to_string()).await.unwrap();
        assert_eq!(get("settings/first").await, None);
        assert!(get("settings/second").await.is_some());
    }

    /// The object of one module and the individual setting of another one never have the same key.
    #[tokio::test]
    async fn settings_1_a_module_can_have_the_id_of_a_setting() {
        let directory = TempDir::new().unwrap();
        let pairs = start(&directory).await;
        let store = of(&pairs, FIRST, ModuleId::new("enabled"));
        save(&store, json!({ "key": "k" })).await.unwrap();
        let default = of(&pairs, FIRST, ModuleId::DEFAULT);
        save(&default, json!({ "enabled": true })).await.unwrap();
        let settings = store.get().await.unwrap();
        assert!(!ON.is_on(&settings) && settings.text(&KEY) == "k");
    }

    #[tokio::test]
    async fn module_8_a_module_is_not_on_if_only_a_part_is_saved() {
        let directory = TempDir::new().unwrap();
        let pairs = start(&directory).await;
        let store = of(&pairs, FIRST, ModuleId::DEFAULT);
        let save = async |values| save(&store, values).await;
        // The other settings can not be changed.
        store.store.fails.store(true, Ordering::Relaxed);
        let on = json!({ "enabled": true, "key": "k" });
        let error = save(on).await.unwrap_err();
        assert!(matches!(error, SaveError::NotSaved(_)), "{error}");
        assert!(!store.is_on().await.unwrap());

        save(json!({ "enabled": true })).await.unwrap();
        assert!(store.is_on().await.unwrap());
        let off = json!({ "enabled": false, "key": "k" });
        let error = save(off).await.unwrap_err();
        assert!(matches!(error, SaveError::PartlySaved(_)), "{error}");
        assert!(!store.is_on().await.unwrap());
        let error = save(json!({ "key": "k" })).await.unwrap_err();
        assert!(matches!(error, SaveError::NotSaved(_)), "{error}");
    }

    #[tokio::test]
    async fn damaged_settings_can_be_saved_again() {
        let directory = TempDir::new().unwrap();
        let pairs = start(&directory).await;
        let store = of(&pairs, FIRST, ModuleId::DEFAULT);
        for key in ["modules/first/default", "modules/first/default/enabled"] {
            pairs
                .set(key.to_string(), "private".to_string())
                .await
                .unwrap();
        }
        // The module does not run with them.
        for error in [
            store.get().await.err().unwrap().to_string(),
            store.is_on().await.err().unwrap().to_string(),
        ] {
            assert_eq!(error, "the stored settings are damaged");
        }
        let shown = store.get_to_change().await.unwrap();
        assert!(!ON.is_on(&shown) && shown.text(&KEY).is_empty());

        save(&store, json!({ "enabled": true, "key": "k" }))
            .await
            .unwrap();
        let settings = store.get().await.unwrap();
        assert!(ON.is_on(&settings) && settings.text(&KEY) == "k");
    }
}
