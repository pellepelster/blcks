//! The cluster this node belongs to.

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

pub mod storage;

use std::sync::Arc;

use async_trait::async_trait;
use blcks_module::{BoxError, Health, Module, ModuleType};
use blcks_raft::{NetworkHealth, Node};
use schemars::{Schema, SchemaGenerator};
use tokio::net::TcpListener;

const TYPE: ModuleType = ModuleType::new("cluster");

/// Joins the cluster, and accepts connections from other nodes.
pub struct RaftClusterModule {
    pub node: Arc<Node>,
    pub listener: TcpListener,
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
