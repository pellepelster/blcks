//! Stores settings by a key and their names on all nodes. Does not know to whom they belong.

use std::collections::BTreeMap;
use std::io;

use blcks_raft::{KeyValueStore, WriteError};
use blcks_settings::{SettingChanges, SettingName};
use serde::de::DeserializeOwned;
use serde_json::{Map, Value};

/// Reads the values as this node knows them, which can lag behind the leader. A change returns once a
/// majority has stored it.
#[derive(Clone)]
pub(crate) struct SettingsStore {
    pairs: KeyValueStore,
    /// Objects can not be changed, as if there was no majority.
    #[cfg(test)]
    pub(crate) fails: std::sync::Arc<std::sync::atomic::AtomicBool>,
}

impl SettingsStore {
    pub(crate) fn new(pairs: KeyValueStore) -> Self {
        Self {
            pairs,
            #[cfg(test)]
            fails: std::sync::Arc::default(),
        }
    }

    /// The value of a setting that is stored on its own, `None` for the default.
    pub(crate) async fn get(&self, key: &str, name: &SettingName) -> io::Result<Option<Value>> {
        let stored = self.pairs.get(key_of_one(key, name)).await?;
        stored.map(|stored| parse(&stored)).transpose()
    }

    /// Changes a setting that is stored on its own.
    pub(crate) async fn set(
        &self,
        key: &str,
        name: &SettingName,
        value: Option<Value>,
    ) -> Result<(), WriteError> {
        let key = key_of_one(key, name);
        match value {
            Some(value) => self.pairs.set(key, value.to_string()).await,
            None => self.pairs.delete(key).await,
        }
    }

    /// The values of settings that are stored together as one object, without the ones that have their
    /// default.
    pub(crate) async fn get_object(&self, key: &str) -> io::Result<BTreeMap<SettingName, Value>> {
        let stored = self.pairs.get(key.to_string()).await?;
        let object: Option<Map<String, Value>> = stored.as_deref().map(parse).transpose()?;
        let values = object.unwrap_or_default().into_iter();
        // Another version can have other names.
        Ok(values
            .filter_map(|(name, value)| Some((SettingName::parse(&name)?, value)))
            .collect())
    }

    /// Changes settings that are stored together as one object, all of them or none. The others
    /// stay the same, also if somebody else changes them at the same time.
    pub(crate) async fn set_object(
        &self,
        key: &str,
        changes: &SettingChanges,
    ) -> Result<(), WriteError> {
        if changes.is_empty() {
            return Ok(());
        }
        #[cfg(test)]
        if self.fails.load(std::sync::atomic::Ordering::Relaxed) {
            return Err(WriteError::NoLeader);
        }
        let change = |stored: Option<&str>| {
            // What is damaged can not be read anymore, so it is replaced.
            let object = stored.map(parse::<Map<String, Value>>);
            let mut object = object.and_then(Result::ok).unwrap_or_default();
            for (name, value) in changes {
                match value {
                    Some(value) => object.insert(name.to_string(), value.clone()),
                    None => object.remove(name.as_str()),
                };
            }
            // Also if nothing is different, because this node possibly does not know the last change.
            Ok(Some(Value::Object(object).to_string()))
        };
        self.pairs.update(key.to_string(), change).await.map(drop)
    }

    /// Deletes all settings that are stored together, if there are some.
    pub(crate) async fn delete_object(&self, key: &str) -> Result<(), WriteError> {
        let stored = self.pairs.get(key.to_string()).await;
        if stored.is_ok_and(|stored| stored.is_none()) {
            return Ok(());
        }
        self.pairs.delete(key.to_string()).await
    }
}

fn key_of_one(key: &str, name: &SettingName) -> String {
    format!("{key}/{name}")
}

/// What was stored can not be read.
#[derive(Debug, thiserror::Error)]
#[error("the stored settings are damaged")]
struct Damaged;

fn parse<T: DeserializeOwned>(stored: &str) -> io::Result<T> {
    // The error would contain a part of the values.
    serde_json::from_str(stored).map_err(|_| io::Error::other(Damaged))
}

/// The default in place of damaged settings, so that they can be shown and saved again.
pub(crate) fn unless_damaged<T: Default>(result: io::Result<T>) -> io::Result<T> {
    match result {
        Err(error) if error.get_ref().is_some_and(|error| error.is::<Damaged>()) => {
            Ok(T::default())
        }
        result => result,
    }
}

#[cfg(test)]
mod tests {
    use serde_json::json;
    use tempfile::TempDir;

    use super::*;
    use crate::tests::start;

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
