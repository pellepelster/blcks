use blcks_module::SettingsSource;
use blcks_module_cluster::testing;
use blcks_raft::KeyValueStore;
use blcks_settings::{Setting, SettingType};
use serde_json::json;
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
    static ON: EnabledSetting = EnabledSetting::new("On", "", false).allow_in_file();
    static KEY: Setting = Setting::new("key", "", "", SettingType::Switch { default: false });

    let directory = TempDir::new().unwrap();
    let (cluster, _) = testing::start(directory.path()).await;
    let known = KnownModule {
        module_type: FIRST,
        id: ModuleId::DEFAULT,
        enabled: Some(&ON),
        settings: None,
    };
    let tree = json!({ "first": { "default": { "enabled": true } } });
    let from_file = SettingsFromFile::new(&serde_json::from_value(tree).unwrap(), &[known]);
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
