//! Starts a cluster of one node for the tests of all crates.

use std::path::Path;
use std::time::Duration;

use blcks_core::NodeHealth;
use blcks_encryption::Secret;
use blcks_encryption::envelope::StorageKey;
use blcks_module::ControllerDataDirectory;
use blcks_raft::{KeyValueStore, Member, Node, PreSharedKey};
use tokio::net::TcpListener;
use tokio::time::sleep;

use crate::{RaftClusterModule, storage};

pub fn secret() -> Secret {
    Secret::new("0123456789abcdef".repeat(2)).expect("it is long enough")
}

/// Has no leader at first. A node that was stopped just now can still use the directory for a moment.
pub async fn start_node(directory: &Path, health: NodeHealth) -> RaftClusterModule {
    let directory = ControllerDataDirectory::new(directory);
    let key = StorageKey::derive(&secret());
    let mut storage = storage::open(&directory, &key);
    for _ in 0..50 {
        if storage.is_ok() {
            break;
        }
        sleep(Duration::from_millis(100)).await;
        storage = storage::open(&directory, &key);
    }
    let member = Member {
        node_id: "node".to_string(),
        address: None,
    };
    let key = PreSharedKey::derive(&secret());
    let node = Node::start(storage.unwrap(), key, member, true, health).await;
    RaftClusterModule {
        node: node.unwrap(),
        listener: TcpListener::bind(("127.0.0.1", 0)).await.unwrap(),
    }
}

/// Waits until the data can be changed.
pub async fn start(directory: &Path) -> (RaftClusterModule, KeyValueStore) {
    let cluster = start_node(directory, NodeHealth::default()).await;
    let pairs = KeyValueStore::new(cluster.node.clone());
    let mut attempts = 0;
    while let Err(error) = pairs.set("leader".to_string(), String::new()).await {
        attempts += 1;
        assert!(attempts < 100, "{error}");
        sleep(Duration::from_millis(100)).await;
    }
    (cluster, pairs)
}
