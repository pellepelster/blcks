//! The cluster this node belongs to.

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

mod entries;
mod settings;
pub mod storage;

use std::sync::Arc;

use async_trait::async_trait;
use blcks_module::{BoxError, EnabledSetting, Health, Module, ModuleId, ModuleType};
use blcks_raft::{KeyValueStore, NetworkHealth, Node};
use schemars::{Schema, SchemaGenerator};
use tokio::net::TcpListener;

pub use self::entries::ModuleEntriesStore;
pub use self::settings::{ModuleSettingsStore, SaveError};

const TYPE: ModuleType = ModuleType::new("cluster");

/// Joins the cluster, and accepts connections from other nodes.
pub struct RaftClusterModule {
    pub node: Arc<Node>,
    pub listener: TcpListener,
}

impl RaftClusterModule {
    /// The settings of one module of this node.
    pub fn settings_of(
        &self,
        module_type: ModuleType,
        id: ModuleId,
        enabled: Option<&'static EnabledSetting>,
    ) -> ModuleSettingsStore {
        let store = KeyValueStore::new(self.node.clone());
        ModuleSettingsStore::new(store, module_type, id, enabled)
    }

    /// A list of one module of this node. Panics if its name is not valid (NAMING-1).
    pub fn entries_of(
        &self,
        module_type: ModuleType,
        id: ModuleId,
        list: &'static str,
    ) -> ModuleEntriesStore {
        let store = KeyValueStore::new(self.node.clone());
        ModuleEntriesStore::new(store, module_type, id, list)
    }
}

#[async_trait]
impl Module for RaftClusterModule {
    fn module_type(&self) -> ModuleType {
        TYPE
    }

    fn name(&self) -> &'static str {
        "cluster"
    }

    async fn health(&self) -> Health {
        self.node.health().await
    }

    fn details_schema(&self, generator: &mut SchemaGenerator) -> Schema {
        generator.subschema_for::<NetworkHealth>()
    }

    async fn start(self: Arc<Self>) -> Result<(), BoxError> {
        self.node.run(&self.listener).await
    }
}
