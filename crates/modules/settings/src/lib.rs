//! The settings of all modules of this node: the configuration (MODULE-6), and what each user has for
//! themselves (SETTINGS-2).

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

mod constants;
mod module;
mod store;
#[cfg(test)]
mod tests;
mod users;

use std::collections::BTreeMap;
use std::sync::{Arc, Mutex};

use async_trait::async_trait;
use blcks_module::keys::key_of;
use blcks_module::{EnabledSetting, Health, HealthStatus, Module, ModuleId, ModuleType};
use blcks_module_cluster::RaftClusterModule;
use blcks_raft::KeyValueStore;
use schemars::{Schema, SchemaGenerator};

use self::constants::TYPE;
pub use self::module::{ConfigurationStore, SaveError};
pub use self::users::UserSettingsStore;

/// Has the only store for the settings of each module, by the key of the module.
pub struct SettingsModule {
    store: KeyValueStore,
    admin: Mutex<BTreeMap<String, Arc<ConfigurationStore>>>,
    users: Mutex<BTreeMap<String, Arc<UserSettingsStore>>>,
}

impl SettingsModule {
    pub fn new(cluster: &RaftClusterModule) -> Self {
        Self {
            store: KeyValueStore::new(cluster.node.clone()),
            admin: Mutex::default(),
            users: Mutex::default(),
        }
    }

    /// The configuration of one module of this node, always the same store. `enabled` has to be the setting
    /// that the module describes, and is only used the first time.
    pub fn of(
        &self,
        module_type: ModuleType,
        id: Option<ModuleId>,
        enabled: Option<&'static EnabledSetting>,
    ) -> Arc<ConfigurationStore> {
        let mut stores = self.admin.lock().unwrap();
        let store = stores.entry(key_of(module_type, id)).or_insert_with(|| {
            let store = self.store.clone();
            Arc::new(ConfigurationStore::new(store, module_type, id, enabled))
        });
        store.clone()
    }

    /// The settings that the users of one module of this node have for themselves, always the same store.
    pub fn of_users(
        &self,
        module_type: ModuleType,
        id: Option<ModuleId>,
    ) -> Arc<UserSettingsStore> {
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
        "Module settings"
    }

    /// The health of the cluster tells whether the settings can be changed.
    async fn health(&self) -> Health {
        Health::new(HealthStatus::Healthy, ())
    }

    fn health_schema(&self, generator: &mut SchemaGenerator) -> Schema {
        generator.subschema_for::<()>()
    }
}
