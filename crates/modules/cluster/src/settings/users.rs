//! Stores the settings that each user has for themselves on all nodes (SETTINGS-2), one object for each user and
//! module.

use std::io;

use async_trait::async_trait;
use blcks_module::{BoxError, ModuleId, ModuleType, UserSettingsSource};
use blcks_raft::{KeyValueStore, WriteError};
use blcks_settings::{SettingChanges, Settings};

use super::store::SettingsStore;
use super::{PREFIX, key_of};

/// Follows the key of the module.
const USER_SETTINGS: &str = "user-settings";

/// The settings of the users of one module, and no others. Reads the values as this node knows them, which can
/// lag behind the leader. A change returns once a majority has stored it.
pub struct UserSettingsStore {
    store: SettingsStore,
    /// What the keys of all users start with.
    prefix: String,
}

impl UserSettingsStore {
    pub(crate) fn new(store: KeyValueStore, module_type: ModuleType, id: ModuleId) -> Self {
        Self {
            store: SettingsStore::new(store),
            prefix: format!("{}/{USER_SETTINGS}/", key_of(module_type, id)),
        }
    }

    /// By the account of the principal, never the email address.
    pub async fn get(&self, account: &str) -> io::Result<Settings> {
        let values = self.store.get_object(&self.key(account)).await?;
        Ok(Settings::new(values))
    }

    /// Changes some settings of one user, all of them or none.
    pub async fn set(&self, account: &str, changes: &SettingChanges) -> Result<(), WriteError> {
        self.store.set_object(&self.key(account), changes).await
    }

    fn key(&self, account: &str) -> String {
        format!("{}{account}", self.prefix)
    }
}

/// Lets a module read the settings of its users, but not change them.
#[async_trait]
impl UserSettingsSource for UserSettingsStore {
    async fn user_settings(&self, account: &str) -> Result<Settings, BoxError> {
        Ok(self.get(account).await?)
    }
}

/// Deletes the settings of users who do not exist anymore. Also those of modules that only other nodes have.
pub struct UserSettingsCleaner(KeyValueStore);

impl UserSettingsCleaner {
    pub(crate) fn new(store: KeyValueStore) -> Self {
        Self(store)
    }

    /// Everything that this node knows about, of all modules. Also succeeds if there is nothing.
    pub async fn delete(&self, account: &str) -> Result<(), WriteError> {
        let all = self.0.list(PREFIX.to_string()).await;
        let all = all.map_err(|error| WriteError::Failed(error.to_string()))?;
        for (key, _) in all {
            // modules/<type>/<id>/user-settings/<account>
            let mut parts = key.split('/').skip(3);
            let own = [Some(USER_SETTINGS), Some(account), None];
            if own.iter().all(|part| parts.next() == *part) {
                self.0.delete(key).await?;
            }
        }
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use blcks_settings::{Setting, SettingType, accept};
    use serde_json::json;
    use tempfile::TempDir;

    use super::*;
    use crate::settings::tests::start;

    const FIRST: ModuleType = ModuleType::new("first");
    static A: Setting = Setting::new("a", "", "", SettingType::Switch { default: false });
    static B: Setting = Setting::new("b", "", "", SettingType::Switch { default: false });

    fn changes(values: serde_json::Value) -> SettingChanges {
        accept(&[&A, &B], values.as_object().unwrap()).unwrap()
    }

    #[tokio::test]
    async fn settings_2_each_user_has_own_settings_for_each_module() {
        let directory = TempDir::new().unwrap();
        let pairs = start(&directory).await;
        let store = |module_type, id| UserSettingsStore::new(pairs.clone(), module_type, id);
        let first = store(FIRST, ModuleId::DEFAULT);
        let on = changes(json!({ "a": true }));
        first.set("u1", &on).await.unwrap();
        let key = "modules/first/default/user-settings/u1".to_string();
        assert_eq!(pairs.get(key).await.unwrap().unwrap(), r#"{"a":true}"#);
        assert!(first.user_settings("u1").await.unwrap().switch(&A));
        assert!(!first.user_settings("u1").await.unwrap().switch(&B));
        assert!(!first.user_settings("u2").await.unwrap().switch(&A));
        for other in [
            store(ModuleType::new("second"), ModuleId::DEFAULT),
            store(FIRST, ModuleId::new("other")),
        ] {
            assert!(!other.get("u1").await.unwrap().switch(&A));
        }

        // At the same time, also by the same user.
        let second = changes(json!({ "b": true }));
        let both = tokio::join!(
            first.set("u1", &second),
            first.set("u2", &on),
            first.set("u2", &second)
        );
        assert!(both.0.is_ok() && both.1.is_ok() && both.2.is_ok());
        for user in ["u1", "u2"] {
            let settings = first.get(user).await.unwrap();
            assert!(settings.switch(&A) && settings.switch(&B), "{user}");
        }
    }

    #[tokio::test]
    async fn settings_2_deletes_the_settings_of_one_user_in_all_modules() {
        let directory = TempDir::new().unwrap();
        let pairs = start(&directory).await;
        let deleted = [
            "modules/first/default/user-settings/u1",
            "modules/second/other/user-settings/u1",
        ];
        let kept = [
            "modules/first/default",
            "modules/first/default/user-settings",
            "modules/first/default/user-settings/u11",
            "modules/first/default/user-settings/u1/a",
            "modules/first/default/other/u1",
            "modules/user-settings/u1",
            "other/first/default/user-settings/u1",
        ];
        for key in deleted.iter().chain(&kept) {
            pairs.set(key.to_string(), "{}".to_string()).await.unwrap();
        }
        let cleaner = UserSettingsCleaner::new(pairs.clone());
        cleaner.delete("u1").await.unwrap();
        cleaner.delete("u1").await.unwrap();
        for key in deleted {
            assert_eq!(pairs.get(key.to_string()).await.unwrap(), None, "{key}");
        }
        for key in kept {
            assert!(pairs.get(key.to_string()).await.unwrap().is_some(), "{key}");
        }
    }
}
