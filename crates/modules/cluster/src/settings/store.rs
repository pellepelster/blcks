//! Stores settings by a key and their names on all nodes. Does not know to whom they belong.

use std::collections::BTreeMap;
use std::io;
use std::time::Duration;

use blcks_raft::{KeyValueStore, WriteError};
use blcks_settings::{SettingChanges, SettingName};
use serde::de::DeserializeOwned;
use serde_json::{Map, Value};
use tokio::time::sleep;

/// How often a change is tried if others change the same value. Together, this is longer than a node
/// usually lags behind the leader.
pub(crate) const MAX_ATTEMPTS: usize = 10;
pub(crate) const RETRY_DELAY: Duration = Duration::from_millis(100);

/// Reads the values as this node knows them, which can lag behind the leader. A change returns once a
/// majority has stored it.
#[derive(Clone)]
pub(super) struct SettingsStore(KeyValueStore);

impl SettingsStore {
    pub(super) fn new(store: KeyValueStore) -> Self {
        Self(store)
    }

    /// The value of a setting that is stored on its own, `None` for the default.
    pub(super) async fn get(&self, key: &str, name: &SettingName) -> io::Result<Option<Value>> {
        let stored = self.0.get(key_of_one(key, name)).await?;
        stored.map(|stored| parse(&stored)).transpose()
    }

    /// Changes a setting that is stored on its own.
    pub(super) async fn set(
        &self,
        key: &str,
        name: &SettingName,
        value: Option<Value>,
    ) -> Result<(), WriteError> {
        let key = key_of_one(key, name);
        match value {
            Some(value) => self.0.set(key, value.to_string()).await,
            None => self.0.delete(key).await,
        }
    }

    /// The values of settings that are stored together as one object, without the ones that have their
    /// default.
    pub(super) async fn get_object(&self, key: &str) -> io::Result<BTreeMap<SettingName, Value>> {
        let (_, object) = self.object(key).await?;
        let values = object.into_iter();
        // Another version can have other names.
        Ok(values
            .filter_map(|(name, value)| Some((SettingName::parse(&name)?, value)))
            .collect())
    }

    /// Changes settings that are stored together as one object, all of them or none. The others
    /// stay the same, also if somebody else changes them at the same time.
    pub(super) async fn set_object(
        &self,
        key: &str,
        changes: &SettingChanges,
    ) -> Result<(), WriteError> {
        if changes.is_empty() {
            return Ok(());
        }
        let mut attempts = 1;
        loop {
            let (stored, mut object) =
                (self.object(key).await).map_err(|error| WriteError::Failed(error.to_string()))?;
            for (name, value) in changes {
                match value {
                    Some(value) => object.insert(name.to_string(), value.clone()),
                    None => object.remove(name.as_str()),
                };
            }
            // Also if nothing is different, because this node possibly does not know the last change.
            let object = Value::Object(object).to_string();
            match self.0.replace(key.to_string(), stored, object).await {
                Err(WriteError::Changed) if attempts < MAX_ATTEMPTS => {
                    attempts += 1;
                    sleep(RETRY_DELAY).await;
                }
                result => return result,
            }
        }
    }

    /// Deletes all settings that are stored together, if there are some.
    pub(super) async fn delete_object(&self, key: &str) -> Result<(), WriteError> {
        let stored = self.0.get(key.to_string()).await;
        if stored.is_ok_and(|stored| stored.is_none()) {
            return Ok(());
        }
        self.0.delete(key.to_string()).await
    }

    /// The settings that are stored together, as text and parsed.
    async fn object(&self, key: &str) -> io::Result<(Option<String>, Map<String, Value>)> {
        let stored = self.0.get(key.to_string()).await?;
        let object = stored.as_deref().map(parse).transpose()?;
        Ok((stored, object.unwrap_or_default()))
    }
}

fn key_of_one(key: &str, name: &SettingName) -> String {
    format!("{key}/{name}")
}

fn parse<T: DeserializeOwned>(stored: &str) -> io::Result<T> {
    // The error would contain a part of the values.
    serde_json::from_str(stored).map_err(|_| io::Error::other("the stored settings are damaged"))
}

#[cfg(test)]
mod tests {
    use serde_json::json;
    use tempfile::TempDir;

    use super::*;
    use crate::settings::tests::start;

    const KEY: SettingName = SettingName::new("key");
    const NAME: SettingName = SettingName::new("name");

    #[tokio::test]
    async fn an_individual_setting_is_not_a_part_of_the_object() {
        let directory = TempDir::new().unwrap();
        let store = SettingsStore::new(start(&directory).await);
        assert_eq!(store.get("a", &KEY).await.unwrap(), None);
        let (own, other) = (json!(true), json!("other"));
        store.set("a", &KEY, Some(own.clone())).await.unwrap();
        let changes = BTreeMap::from([(KEY, Some(other.clone()))]);
        store.set_object("a", &changes).await.unwrap();
        assert_eq!(store.get("a", &KEY).await.unwrap(), Some(own));
        let object = || BTreeMap::from([(KEY, other.clone())]);
        assert_eq!(store.get_object("a").await.unwrap(), object());

        store.set("a", &KEY, None).await.unwrap();
        assert_eq!(store.get("a", &KEY).await.unwrap(), None);
        assert_eq!(store.get_object("a").await.unwrap(), object());
        store.delete_object("a").await.unwrap();
        assert!(store.get_object("a").await.unwrap().is_empty());
        // There is nothing left to delete.
        store.delete_object("a").await.unwrap();
    }

    #[tokio::test]
    async fn keeps_what_only_other_versions_know() {
        let directory = TempDir::new().unwrap();
        let pairs = start(&directory).await;
        let store = SettingsStore::new(pairs.clone());
        let old = json!({ "key": "k", "new": 1, "not valid": 1 }).to_string();
        pairs.set("a".to_string(), old).await.unwrap();
        let changes = BTreeMap::from([(NAME, Some(json!("n"))), (KEY, None)]);
        store.set_object("a", &changes).await.unwrap();
        let expected = json!({ "name": "n", "new": 1, "not valid": 1 });
        let stored = pairs.get("a".to_string()).await.unwrap().unwrap();
        assert_eq!(serde_json::from_str::<Value>(&stored).unwrap(), expected);
    }

    #[tokio::test]
    async fn module_6_changes_of_an_object_at_the_same_time_do_not_get_lost() {
        let directory = TempDir::new().unwrap();
        let store = SettingsStore::new(start(&directory).await);
        for round in 0..20 {
            let (key, name) = (json!(format!("k-{round}")), json!(format!("n-{round}")));
            let first = BTreeMap::from([(KEY, Some(key.clone()))]);
            let second = BTreeMap::from([(NAME, Some(name.clone()))]);
            let both = tokio::join!(
                store.set_object("a", &first),
                store.set_object("a", &second)
            );
            assert!(both.0.is_ok() && both.1.is_ok());
            let expected = BTreeMap::from([(KEY, key), (NAME, name)]);
            assert_eq!(store.get_object("a").await.unwrap(), expected);
        }
    }
}
