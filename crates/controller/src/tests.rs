//! Checks what applies to all parts of a node together.

use std::path::Path;
use std::sync::Arc;
use std::time::Duration;

use async_trait::async_trait;
use blcks_authentication::{KnownUser, UserDirectory};
use blcks_core::NodeHealth;
use blcks_encryption::Secret;
use blcks_encryption::envelope::StorageKey;
use blcks_module::{
    BoxError, ControllerDataDirectory, Module, Progress, SettingsSource, UserSettingsSource,
};
use blcks_module_cluster::{RaftClusterModule, storage};
use blcks_module_grocery::{GroceryModule, GroceryStorage};
use blcks_module_openrouter::OpenRouterModule;
use blcks_raft::{KeyValueStore, Member, Node, PreSharedKey};
use blcks_settings::Settings;
use tempfile::TempDir;
use tokio::net::TcpListener;
use tokio::runtime::Runtime;
use tokio::time::sleep;

fn secret() -> Secret {
    Secret::new("0123456789abcdef".repeat(2)).unwrap()
}

/// The node gets its own runtime, so that shutting it down stops the node like a crash would.
async fn start(directory: &Path) -> (Runtime, Arc<Node>) {
    let runtime = Runtime::new().unwrap();
    let directory = ControllerDataDirectory::new(directory);
    let node = runtime
        .spawn(async move {
            let key = StorageKey::derive(&secret());
            // The database stays locked until a stopped node is gone completely.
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
            let node = Node::start(storage.unwrap(), key, member, true, NodeHealth::default())
                .await
                .unwrap();
            let listener = TcpListener::bind(("127.0.0.1", 0)).await.unwrap();
            let cluster = RaftClusterModule {
                node: node.clone(),
                listener,
            };
            tokio::spawn(Arc::new(cluster).start());
            node
        })
        .await
        .unwrap();
    (runtime, node)
}

async fn eventually(what: &str, condition: impl AsyncFn() -> bool) {
    for _ in 0..200 {
        if condition().await {
            return;
        }
        sleep(Duration::from_millis(100)).await;
    }
    panic!("timed out waiting until {what}");
}

/// Set for the process that is started by the test of DATA-1.
const DATA_DIR_VARIABLE: &str = "BLCKS_TEST_DATA_DIR";

/// Uses a process of its own, because the directories checked apply to a whole process.
#[test]
fn data_1_stores_nothing_outside_of_the_data_directory() {
    let root = TempDir::new().unwrap();
    let directory = |name: &str| {
        let path = root.path().join(name);
        std::fs::create_dir(&path).unwrap();
        path
    };
    let data = directory("data");
    let others = ["work", "temporary", "home"].map(directory);
    let output = std::process::Command::new(std::env::current_exe().unwrap())
        .args(["--ignored", "--exact", "tests::data_1_workload"])
        .env(DATA_DIR_VARIABLE, &data)
        .current_dir(&others[0])
        .env("TMPDIR", &others[1])
        .env("HOME", &others[2])
        .output()
        .unwrap();
    let text = String::from_utf8_lossy(&output.stdout);
    assert!(
        output.status.success() && text.contains("1 passed"),
        "{text}"
    );

    // MODULE-3: only the directories of the modules.
    assert_eq!(names(&data), ["modules"]);
    assert_eq!(names(&data.join("modules")), ["cluster", "grocery"]);
    for other in others {
        let files: Vec<_> = std::fs::read_dir(&other).unwrap().collect();
        assert!(files.is_empty(), "{files:?}");
    }
    assert_eq!(std::fs::read_dir(root.path()).unwrap().count(), 4);
}

fn names(directory: &Path) -> Vec<String> {
    let mut names: Vec<_> = std::fs::read_dir(directory)
        .unwrap()
        .map(|entry| entry.unwrap().file_name().into_string().unwrap())
        .collect();
    names.sort();
    names
}

/// The smallest image that is accepted.
const PHOTO: &[u8] =
    b"GIF89a\x01\0\x01\0\x80\0\0\0\0\0\xFF\xFF\xFF\x2C\0\0\0\0\x01\0\x01\0\0\x02\x02\x44\x01\0;";

#[async_trait]
impl UserSettingsSource for NoSettings {
    async fn user_settings(&self, _: &str) -> Result<Settings, BoxError> {
        Ok(Settings::default())
    }
}

struct NoUsers;

#[async_trait]
impl UserDirectory for NoUsers {
    async fn find(&self, _: &str) -> Result<Option<KnownUser>, BoxError> {
        Ok(None)
    }
}

struct NoSettings;

#[async_trait]
impl SettingsSource for NoSettings {
    async fn settings(&self) -> Result<Option<Settings>, BoxError> {
        Ok(Some(Settings::default()))
    }
}

/// Everything that makes a node store something: a start, changes, a snapshot, a restart, and local
/// data.
#[tokio::test]
#[ignore = "only started by the test of DATA-1"]
async fn data_1_workload() {
    let Some(data) = std::env::var_os(DATA_DIR_VARIABLE) else {
        return;
    };
    let (runtime, node) = start(Path::new(&data)).await;
    let store = KeyValueStore::new(node.clone());
    eventually("a write succeeds", async || {
        (store.set("a".to_string(), "1".to_string()).await).is_ok()
    })
    .await;
    node.create_snapshot().await.unwrap();
    drop((store, node));
    runtime.shutdown_background();

    let (runtime, node) = start(Path::new(&data)).await;
    let store = KeyValueStore::new(node);
    eventually("the value is there again", async || {
        store.get("a".to_string()).await.unwrap().as_deref() == Some("1")
    })
    .await;

    let key = StorageKey::derive(&secret());
    let storage = GroceryStorage::open(&ControllerDataDirectory::new(&data), &[key]).unwrap();
    let openrouter = OpenRouterModule::new(NoSettings, None).unwrap();
    let grocery = GroceryModule::new(
        storage,
        NoSettings,
        Arc::new(openrouter),
        Arc::new(NoUsers),
        NoSettings,
    );
    let (progress, _steps) = Progress::new();
    grocery.pre_start(progress).await.unwrap();
    let photo = grocery.add_photo("a", PHOTO).await.unwrap().id;
    // Also makes a small copy.
    grocery.own_photo("a", photo, Some(128)).await.unwrap();
    runtime.shutdown_background();
}
