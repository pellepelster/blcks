//! The cluster this node belongs to.

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

mod connections;
pub mod health;
mod membership;
pub mod model;
mod network;
mod node;
mod options;
mod status;
pub mod storage;
#[cfg(test)]
mod tests;

use std::sync::Arc;

use async_trait::async_trait;
use blcks_module_api::{BoxError, Health, Module, ModuleId};
use tokio::net::TcpListener;

pub use self::network::transport::PreSharedKey;
pub use self::node::{Node, WriteError};
pub use self::options::{ClusterOptions, NoCluster};
pub use self::status::NodeStatus;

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
        tokio::select! {
            // As text, because the program prints the debug output of the error when it ends.
            Err(error) = self.node.clone().join_cluster() => Err(error.to_string().into()),
            // Nothing works anymore, and only a restart can help.
            error = self.node.raft_stopped() => Err(format!("Raft has stopped: {error}").into()),
            () = self.node.clone().accept_connections(&self.listener) => Ok(()),
            () = self.node.refresh_status(status::REFRESH_INTERVAL) => Ok(()),
        }
    }
}
