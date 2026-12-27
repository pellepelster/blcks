//! Access to the key-value pairs of a cluster.

use std::io;
use std::sync::Arc;

use blcks_raft::{Node, Payload, WriteError};

use crate::state::{self, Command};

/// The storage of the node must have been opened with `KeyValueState`.
pub struct KeyValueStore(Arc<Node>);

impl KeyValueStore {
    pub fn new(node: Arc<Node>) -> Self {
        Self(node)
    }

    /// The value as this node knows it, which can lag behind the leader.
    pub async fn get(&self, key: String) -> io::Result<Option<String>> {
        self.0
            .read(move |connection| state::get(connection, &key))
            .await
    }

    /// Returns once a majority has stored it.
    pub async fn set(&self, key: String, value: String) -> Result<(), WriteError> {
        self.change(&Command::Set { key, value }).await
    }

    /// Returns once a majority has stored it. The key does not have to exist.
    pub async fn delete(&self, key: String) -> Result<(), WriteError> {
        self.change(&Command::Delete { key }).await
    }

    async fn change(&self, command: &Command) -> Result<(), WriteError> {
        let change =
            Payload::new(command).map_err(|error| WriteError::Failed(error.to_string()))?;
        self.0.write(change).await
    }
}

#[cfg(test)]
mod tests {
    use std::time::Duration;

    use blcks_core::registry::NodeHealth;
    use blcks_encryption::envelope::StorageKey;
    use blcks_encryption::secret::Secret;
    use blcks_raft::model::Member;
    use blcks_raft::{PreSharedKey, Storage};
    use tempfile::TempDir;
    use tokio::time::sleep;

    use super::*;
    use crate::KeyValueState;

    #[tokio::test]
    async fn changes_are_visible_once_they_are_confirmed() {
        let directory = TempDir::new().unwrap();
        let secret = Secret::new("0123456789abcdef".repeat(2)).unwrap();
        let path = directory.path().join("a.db");
        let storage =
            Storage::open(&path, &[StorageKey::derive(&secret)], 1, KeyValueState).unwrap();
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
