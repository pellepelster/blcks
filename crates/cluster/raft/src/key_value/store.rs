//! Access to the key-value pairs of a cluster.

use std::io;
use std::sync::Arc;

use tokio::time::sleep;

use super::list::KeyValueList;
use super::model::Command;
use super::state;
use crate::constants::{MAX_ATTEMPTS, RETRY_DELAY};
use crate::key_value::Payload;
use crate::{Node, WriteError};

/// The only way to write state that is the same on all nodes (DATA-4).
#[derive(Clone)]
pub struct KeyValueStore(Arc<Node>);

impl KeyValueStore {
    pub fn new(node: Arc<Node>) -> Self {
        Self(node)
    }

    /// Only the pairs whose keys start with the prefix, by the rest of the key.
    pub fn below(self, prefix: String) -> KeyValueList {
        KeyValueList::new(self, prefix)
    }

    /// The value as this node knows it, which can lag behind the leader.
    pub async fn get(&self, key: String) -> io::Result<Option<String>> {
        self.0
            .read(move |connection| state::get(connection, &key))
            .await
    }

    /// All pairs whose key starts with the prefix as this node knows them, sorted by the key.
    pub async fn list(&self, prefix: String) -> io::Result<Vec<(String, String)>> {
        self.0
            .read(move |connection| state::list(connection, &prefix))
            .await
    }

    /// Returns once a majority has stored it.
    pub async fn set(&self, key: String, value: String) -> Result<(), WriteError> {
        self.write(&Command::Set { key, value }).await
    }

    /// Never replaces a value: fails with `WriteError::Changed` if there already is one, also if this node does
    /// not know it yet.
    pub async fn add(&self, key: String, value: String) -> Result<(), WriteError> {
        self.replace(key, None, value).await
    }

    /// Sets the value only if nobody has changed it since it was read as `expected`. Otherwise, this fails
    /// with `WriteError::Changed`, also if this node does not know the current value yet.
    pub async fn replace(
        &self,
        key: String,
        expected: Option<String>,
        value: String,
    ) -> Result<(), WriteError> {
        let command = Command::Replace {
            key,
            expected,
            value,
        };
        self.write(&command).await
    }

    /// Replaces the value with what `change` makes of it, and never overwrites the changes of others: then
    /// `change` is called again with the new value. Returns whether something was stored, which is not the
    /// case if `change` returns `None`.
    pub async fn update(
        &self,
        key: String,
        change: impl Fn(Option<&str>) -> Result<Option<String>, String>,
    ) -> Result<bool, WriteError> {
        let mut attempts = 1;
        loop {
            let stored = self.get(key.clone()).await;
            let stored = stored.map_err(|error| WriteError::Failed(error.to_string()))?;
            let value = change(stored.as_deref()).map_err(WriteError::Failed)?;
            let Some(value) = value else {
                return Ok(false);
            };
            match self.replace(key.clone(), stored, value).await {
                Err(WriteError::Changed) if attempts < MAX_ATTEMPTS => {
                    attempts += 1;
                    sleep(RETRY_DELAY).await;
                }
                result => return result.map(|()| true),
            }
        }
    }

    /// Changes a value, and returns whether there is one. Never adds a value again that others delete at the
    /// same time, and never overwrites their changes: then `change` is called again with the new value.
    pub async fn update_existing(
        &self,
        key: String,
        change: impl Fn(&str) -> Result<String, String>,
    ) -> Result<bool, WriteError> {
        let change = |stored: Option<&str>| stored.map(&change).transpose();
        self.update(key, change).await
    }

    /// Returns once a majority has stored it. The key does not have to exist.
    pub async fn delete(&self, key: String) -> Result<(), WriteError> {
        self.write(&Command::Delete { key }).await
    }

    async fn write(&self, command: &Command) -> Result<(), WriteError> {
        let change =
            Payload::new(command).map_err(|error| WriteError::Failed(error.to_string()))?;
        self.0.write(change).await
    }
}

#[cfg(test)]
mod tests {
    use std::time::Duration;

    use blcks_core::NodeHealth;
    use blcks_encryption::Secret;
    use blcks_encryption::envelope::StorageKey;
    use tempfile::TempDir;
    use tokio::time::sleep;

    use super::*;
    use crate::model::Member;
    use crate::{PreSharedKey, Storage};

    #[tokio::test]
    async fn changes_are_visible_once_they_are_confirmed() {
        let directory = TempDir::new().unwrap();
        let secret = Secret::new("0123456789abcdef".repeat(2)).unwrap();
        let path = directory.path().join("a.db");
        let storage = Storage::open(&path, &[StorageKey::derive(&secret)]).unwrap();
        let member = Member {
            node_id: "node".to_string(),
            address: None,
        };
        let key = PreSharedKey::derive(&secret);
        let node = Node::start(storage, key, member, true, NodeHealth::default()).await;
        let store = KeyValueStore::new(node.unwrap());

        let key = || "a".to_string();
        assert_eq!(store.get(key()).await.unwrap(), None);
        let mut attempts = 0;
        // There is no leader at first.
        while let Err(error) = store.set(key(), "1".to_string()).await {
            attempts += 1;
            assert!(attempts < 100, "{error}");
            sleep(Duration::from_millis(100)).await;
        }
        assert_eq!(store.get(key()).await.unwrap().unwrap(), "1");
        store.delete(key()).await.unwrap();
        assert_eq!(store.get(key()).await.unwrap(), None);
    }
}
