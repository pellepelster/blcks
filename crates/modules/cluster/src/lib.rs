//! The cluster this node belongs to.

// Tests can use files directly (DATA-3).
#![cfg_attr(
    any(test, feature = "testing"),
    allow(clippy::disallowed_methods, clippy::disallowed_types)
)]

mod api;
mod constants;
mod entries;
pub mod keys;
mod model;
pub mod storage;
#[cfg(any(test, feature = "testing"))]
pub mod testing;
#[cfg(test)]
mod tests;
pub mod texts;
mod user_data;

use std::sync::Arc;

use async_trait::async_trait;
use axum::extract::Path;
use axum::http::Method;
use blcks_endpoint::{Endpoint, Permission};
use blcks_module::{BoxError, Health, Module, ModuleId, ModuleType};
use blcks_raft::{KeyValueStore, NetworkHealth, Node};
use schemars::{Schema, SchemaGenerator};
use tokio::net::TcpListener;

pub use self::api::{no_leader, not_changed, not_written};
use self::constants::{KEY_PATH, TYPE};
pub use self::entries::ModuleEntriesStore;
pub use self::user_data::{TemporaryData, UserDataCleaner, UserDataKey, UserDataStore};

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
        "Cluster"
    }

    async fn health(&self) -> Health {
        self.node.health().await
    }

    fn health_schema(&self, generator: &mut SchemaGenerator) -> Schema {
        generator.subschema_for::<NetworkHealth>()
    }

    fn endpoints(self: Arc<Self>) -> Vec<Endpoint> {
        use Permission::{DataRead, DataWrite, HealthRead};
        use api::describe_status;
        use api::key_value::{self, describe_delete, describe_read, describe_write};
        let node = self.node.clone();
        let first = KeyValueStore::new(node.clone());
        let (second, third) = (first.clone(), first.clone());
        let status = move || api::status(node);
        let read = move |Path(key)| key_value::read(first, key);
        let write = move |Path(key), value: String| key_value::write(second, key, value);
        let delete = move |Path(key)| key_value::delete(third, key);
        vec![
            Endpoint::new(Method::GET, "/status", HealthRead, status, describe_status),
            Endpoint::new(Method::GET, KEY_PATH, DataRead, read, describe_read),
            Endpoint::new(Method::PUT, KEY_PATH, DataWrite, write, describe_write),
            Endpoint::new(Method::DELETE, KEY_PATH, DataWrite, delete, describe_delete),
        ]
    }

    async fn start(self: Arc<Self>) -> Result<(), BoxError> {
        self.node.run(&self.listener).await
    }
}
