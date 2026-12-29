use std::time::Duration;

use blcks_core::NodeHealth;
use blcks_encryption::Secret;
use blcks_encryption::envelope::StorageKey;
use blcks_module::ControllerDataDirectory;
use blcks_raft::{KeyValueStore, Member, Node, PreSharedKey};
use tempfile::TempDir;
use tokio::time::sleep;

use crate::storage;

/// Starts a node, and waits until its data can be changed.
pub(crate) async fn start(directory: &TempDir) -> KeyValueStore {
    let secret = Secret::new("0123456789abcdef".repeat(2)).unwrap();
    let directory = ControllerDataDirectory::new(directory.path());
    let storage = storage::open(&directory, &StorageKey::derive(&secret)).unwrap();
    let member = Member {
        node_id: "node".to_string(),
        address: None,
    };
    let key = PreSharedKey::derive(&secret);
    let node = Node::start(storage, key, member, true, NodeHealth::default()).await;
    let pairs = KeyValueStore::new(node.unwrap());
    let mut attempts = 0;
    // There is no leader at first.
    while let Err(error) = pairs.set("leader".to_string(), String::new()).await {
        attempts += 1;
        assert!(attempts < 100, "{error}");
        sleep(Duration::from_millis(100)).await;
    }
    pairs
}
