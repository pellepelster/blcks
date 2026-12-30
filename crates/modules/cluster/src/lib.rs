//! The cluster this node belongs to.

// Tests can use files directly (DATA-3).
#![cfg_attr(
    any(test, feature = "testing"),
    allow(clippy::disallowed_methods, clippy::disallowed_types)
)]

mod api;
mod entries;
pub mod keys;
pub mod storage;
#[cfg(any(test, feature = "testing"))]
pub mod testing;
#[cfg(test)]
mod tests;
pub mod texts;
mod user_data;

use std::sync::Arc;

use async_trait::async_trait;
use blcks_endpoint::Endpoint;
use blcks_module::{BoxError, Health, Module, ModuleId, ModuleType};
use blcks_raft::{KeyValueStore, NetworkHealth, Node};
use schemars::{Schema, SchemaGenerator};
use tokio::net::TcpListener;

pub use self::api::{no_leader, not_changed, not_written};
pub use self::entries::ModuleEntriesStore;
pub use self::user_data::{TemporaryData, UserDataCleaner, UserDataKey, UserDataStore};

const TYPE: ModuleType = ModuleType::new("cluster");

/// Joins the cluster, and accepts connections from other nodes.
pub struct RaftClusterModule {
    pub node: Arc<Node>,
    pub listener: TcpListener,
}

impl RaftClusterModule {
    /// What one module of this node knows about each user. Panics if the name of the list is not valid
    /// (NAMING-1).
    pub fn user_data_of(
        &self,
        module_type: ModuleType,
        id: ModuleId,
        list: &'static str,
    ) -> UserDataStore {
        let store = KeyValueStore::new(self.node.clone());
        UserDataStore::new(store, module_type, id, list)
    }

    /// Deletes the data about users of all modules.
    pub fn user_data_cleaner(&self) -> UserDataCleaner {
        UserDataCleaner::new(KeyValueStore::new(self.node.clone()))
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

    fn health_schema(&self, generator: &mut SchemaGenerator) -> Schema {
        generator.subschema_for::<NetworkHealth>()
    }

    fn endpoints(self: Arc<Self>) -> Vec<Endpoint> {
        api::endpoints(&self.node)
    }

    async fn start(self: Arc<Self>) -> Result<(), BoxError> {
        self.node.run(&self.listener).await
    }
}
