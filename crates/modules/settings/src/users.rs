//! Stores the settings that each user has for themselves on all nodes (SETTINGS-2), one object for each user and
//! module.

use std::io;

use async_trait::async_trait;
use blcks_module::{BoxError, ModuleId, ModuleType, UserSettingsSource};
use blcks_module_cluster::keys::key_of;
use blcks_raft::{KeyValueStore, WriteError};
use blcks_settings::{SettingChanges, Settings};

use crate::store::{SettingsStore, unless_damaged};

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

    /// The same, but damaged settings have their defaults, so that the user can save them again.
    pub async fn get_to_change(&self, account: &str) -> io::Result<Settings> {
        let values = self.store.get_object(&self.key(account)).await;
        Ok(Settings::new(unless_damaged(values)?))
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

#[cfg(test)]
mod tests {
    use blcks_settings::{Setting, SettingType, accept};
    use serde_json::json;
    use tempfile::TempDir;

    use super::*;
    use crate::tests::start;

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
}
