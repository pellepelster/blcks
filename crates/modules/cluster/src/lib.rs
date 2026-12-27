//! The cluster this node belongs to.

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

mod options;
pub mod storage;

use std::sync::Arc;

use async_trait::async_trait;
use blcks_module::{BoxError, Health, Module, ModuleId};
use blcks_raft::{Node, health};
use tokio::net::TcpListener;

pub use self::options::{ClusterOptions, NoCluster};

pub const ID: ModuleId = ModuleId::new("cluster");

/// Joins the cluster, and accepts connections from other nodes.
pub struct RaftClusterModule {
    pub node: Arc<Node>,
    pub listener: TcpListener,
}

#[async_trait]
impl Module for RaftClusterModule {
    fn id(&self) -> ModuleId {
        ID
    }

    fn name(&self) -> &'static str {
        "cluster"
    }

    async fn health(&self) -> Health {
        let health = health::check_network(&self.node).await;
        Health::new(health.status, health)
    }

    async fn start(self: Arc<Self>) -> Result<(), BoxError> {
        self.node.run(&self.listener).await
    }
}
