//! The settings of all modules of this node: those of administrators (MODULE-6), and the ones that each user has
//! (SETTINGS-2).

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

mod file;
mod module;
mod store;
#[cfg(test)]
mod tests;
mod users;

use std::collections::BTreeMap;
use std::sync::{Arc, Mutex};

use async_trait::async_trait;
use blcks_module::{EnabledSetting, Health, HealthStatus, Module, ModuleId, ModuleType};
use blcks_module_cluster::RaftClusterModule;
use blcks_module_cluster::keys::key_of;
use blcks_raft::KeyValueStore;
use schemars::{Schema, SchemaGenerator};

pub use self::file::{KnownModule, SettingsFromFile, SettingsTree};
pub use self::module::{ModuleSettingsStore, SaveError};
pub use self::users::UserSettingsStore;

/// `settings` is already a part of the paths of the API (MODULE-5).
const TYPE: ModuleType = ModuleType::new("module-settings");

/// Has the only store for the settings of each module, by the key of the module.
pub struct SettingsModule {
    store: KeyValueStore,
    /// Used in place of the replicated admin settings, only on this node (SETTINGS-3).
    from_file: SettingsFromFile,
    admin: Mutex<BTreeMap<String, Arc<ModuleSettingsStore>>>,
    users: Mutex<BTreeMap<String, Arc<UserSettingsStore>>>,
}

impl SettingsModule {
    pub fn new(cluster: &RaftClusterModule, from_file: SettingsFromFile) -> Self {
        Self {
            store: KeyValueStore::new(cluster.node.clone()),
            from_file,
            admin: Mutex::default(),
            users: Mutex::default(),
        }
    }

    /// The admin settings of one module of this node, always the same store. `enabled` has to be the setting
    /// that the module describes, and is only used the first time.
    pub fn of(
        &self,
        module_type: ModuleType,
        id: ModuleId,
        enabled: Option<&'static EnabledSetting>,
    ) -> Arc<ModuleSettingsStore> {
        let mut stores = self.admin.lock().unwrap();
        let store = stores.entry(key_of(module_type, id)).or_insert_with(|| {
            let store = ModuleSettingsStore::new(self.store.clone(), module_type, id, enabled);
            Arc::new(store.with_file(self.from_file.of(module_type, id)))
        });
        store.clone()
    }

    /// The settings that the users of one module of this node have for themselves, always the same store.
    pub fn of_users(&self, module_type: ModuleType, id: ModuleId) -> Arc<UserSettingsStore> {
        let mut stores = self.users.lock().unwrap();
        let store = stores.entry(key_of(module_type, id)).or_insert_with(|| {
            Arc::new(UserSettingsStore::new(self.store.clone(), module_type, id))
        });
        store.clone()
    }
}

#[async_trait]
impl Module for SettingsModule {
    fn module_type(&self) -> ModuleType {
        TYPE
    }

    fn name(&self) -> &'static str {
        "module settings"
    }

    /// The health of the cluster tells whether the settings can be changed.
    async fn health(&self) -> Health {
        Health::new(HealthStatus::Healthy, ())
    }

    fn details_schema(&self, generator: &mut SchemaGenerator) -> Schema {
        generator.subschema_for::<()>()
    }
}
