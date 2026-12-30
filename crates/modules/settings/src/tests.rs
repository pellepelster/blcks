use blcks_module_cluster::testing;
use blcks_raft::KeyValueStore;
use tempfile::TempDir;

use super::*;

/// Starts a node, and waits until its data can be changed.
pub(crate) async fn start(directory: &TempDir) -> KeyValueStore {
    testing::start(directory.path()).await.1
}

#[tokio::test]
async fn each_module_has_one_store() {
    const FIRST: ModuleType = ModuleType::new("first");
    const OTHER: ModuleId = ModuleId::new("other");
    static ON: EnabledSetting = EnabledSetting::new("On", "", false);

    let directory = TempDir::new().unwrap();
    let (cluster, _) = testing::start(directory.path()).await;
    let settings = SettingsModule::new(&cluster);

    let store = settings.of(FIRST, ModuleId::DEFAULT, Some(&ON));
    assert!(Arc::ptr_eq(
        &store,
        &settings.of(FIRST, ModuleId::DEFAULT, Some(&ON))
    ));
    let other = settings.of(FIRST, OTHER, Some(&ON));
    assert!(!Arc::ptr_eq(&store, &other));

    let users = settings.of_users(FIRST, ModuleId::DEFAULT);
    assert!(Arc::ptr_eq(
        &users,
        &settings.of_users(FIRST, ModuleId::DEFAULT)
    ));
    assert!(!Arc::ptr_eq(&users, &settings.of_users(FIRST, OTHER)));
}
