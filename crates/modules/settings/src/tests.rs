use std::time::Duration;

use blcks_core::NodeHealth;
use blcks_encryption::Secret;
use blcks_encryption::envelope::StorageKey;
use blcks_module::{ControllerDataDirectory, SettingsSource};
use blcks_module_cluster::{RaftClusterModule, storage};
use blcks_raft::{KeyValueStore, Member, Node, PreSharedKey};
use blcks_settings::{Setting, SettingType};
use serde_json::json;
use tempfile::TempDir;
use tokio::net::TcpListener;
use tokio::time::sleep;

use super::*;

/// Starts a node, and waits until its data can be changed.
pub(crate) async fn start(directory: &TempDir) -> KeyValueStore {
    KeyValueStore::new(start_node(directory).await)
}

async fn start_node(directory: &TempDir) -> Arc<Node> {
    let secret = Secret::new("0123456789abcdef".repeat(2)).unwrap();
    let directory = ControllerDataDirectory::new(directory.path());
    let storage = storage::open(&directory, &StorageKey::derive(&secret)).unwrap();
    let member = Member {
        node_id: "node".to_string(),
        address: None,
    };
    let key = PreSharedKey::derive(&secret);
    let node = Node::start(storage, key, member, true, NodeHealth::default()).await;
    let node = node.unwrap();
    let pairs = KeyValueStore::new(node.clone());
    let mut attempts = 0;
    // There is no leader at first.
    while let Err(error) = pairs.set("leader".to_string(), String::new()).await {
        attempts += 1;
        assert!(attempts < 100, "{error}");
        sleep(Duration::from_millis(100)).await;
    }
    node
}

#[tokio::test]
async fn each_module_has_one_store() {
    const FIRST: ModuleType = ModuleType::new("first");
    const OTHER: ModuleId = ModuleId::new("other");
    static ON: EnabledSetting = EnabledSetting::new("On", "", false).allow_in_file();
    static KEY: Setting = Setting::new("key", "", "", SettingType::Switch { default: false });

    let directory = TempDir::new().unwrap();
    let node = start_node(&directory).await;
    let listener = TcpListener::bind(("127.0.0.1", 0)).await.unwrap();
    let known = KnownModule {
        module_type: FIRST,
        id: ModuleId::DEFAULT,
        enabled: Some(&ON),
        settings: None,
    };
    let tree = json!({ "first": { "default": { "enabled": true } } });
    let from_file = SettingsFromFile::new(&serde_json::from_value(tree).unwrap(), &[known]);
    let cluster = RaftClusterModule { node, listener };
    let settings = SettingsModule::new(&cluster, from_file.ok().unwrap());

    let store = settings.of(FIRST, ModuleId::DEFAULT, Some(&ON));
    assert!(Arc::ptr_eq(
        &store,
        &settings.of(FIRST, ModuleId::DEFAULT, Some(&ON))
    ));
    // It has the values of the file, and others do not get them.
    assert!(store.is_on().await.unwrap() && !store.is_from_file(KEY.name()));
    let other = settings.of(FIRST, OTHER, Some(&ON));
    assert!(!Arc::ptr_eq(&store, &other) && !other.is_on().await.unwrap());

    let users = settings.of_users(FIRST, ModuleId::DEFAULT);
    assert!(Arc::ptr_eq(
        &users,
        &settings.of_users(FIRST, ModuleId::DEFAULT)
    ));
    assert!(!Arc::ptr_eq(&users, &settings.of_users(FIRST, OTHER)));
}
