//! A member of the cluster.

mod changes;
mod connections;
mod membership;

use std::collections::{BTreeMap, HashMap};
use std::io;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use blcks_core::NodeHealth;
use blcks_module::BoxError;
use openraft::async_runtime::WatchReceiver;
use openraft::{Config, Raft, RaftMetrics};
use rusqlite::Connection;
use schemars::JsonSchema;
use serde::Serialize;
use tokio::net::TcpListener;
use tokio::sync::Mutex as AsyncMutex;
use uuid::Uuid;

pub use self::changes::WriteError;
#[cfg(test)]
pub(crate) use self::membership::DuplicateNodeId;
use crate::health::{REFRESH_INTERVAL, StatusService};
use crate::model::{Member, PeerAddress, RaftId, TypeConfig};
use crate::network::transport::PreSharedKey;
use crate::network::{Peers, RaftState};
use crate::storage::Storage;

pub(super) const JOIN_TIMEOUT: Duration = Duration::from_secs(30);

/// The cluster as a node sees it.
#[derive(Serialize, JsonSchema)]
pub struct ClusterStatus {
    /// The node that answers.
    id: String,
    /// The node that all changes go through, null if there is none right now.
    leader: Option<String>,
    /// Increases with each election of a leader.
    term: u64,
    /// The last log entry that this node has applied.
    last_applied: Option<u64>,
    members: Vec<MemberStatus>,
}

/// A node of the cluster.
#[derive(Serialize, JsonSchema)]
struct MemberStatus {
    id: String,
    /// Where other nodes can connect to, null if they can not.
    address: Option<PeerAddress>,
    /// Whether its vote counts for elections and changes.
    voter: bool,
    /// Whether the node that answers is connected to it.
    connected: bool,
}

pub struct Node {
    pub(super) id: RaftId,
    pub(super) storage: Storage,
    pub(super) peers: Peers,
    pub(super) raft: Raft<TypeConfig, Storage>,
    /// How this node wants to be listed in the cluster.
    pub(super) member: Member,
    pub(super) key: PreSharedKey,
    /// Held while a member is added or changed, so that two nodes can not get the same node ID.
    pub(super) membership_change: AsyncMutex<()>,
    /// Addresses that are kept connected, and whether this is independent of the members.
    pub(super) dialed: Mutex<HashMap<PeerAddress, bool>>,
    /// The health of all nodes.
    pub(super) status: StatusService,
}

impl Node {
    pub async fn start(
        storage: Storage,
        key: PreSharedKey,
        member: Member,
        bootstrap: bool,
        health: NodeHealth,
    ) -> Result<Arc<Self>, BoxError> {
        let config = Config {
            cluster_name: "blcks".to_string(),
            heartbeat_interval: 500,
            election_timeout_min: 1500,
            election_timeout_max: 3000,
            install_snapshot_timeout: 60_000,
            // Nodes that lost their connection do not disturb the others when they come back.
            enable_pre_vote: Some(true),
            ..Config::default()
        };
        let id = storage.raft_id().await?;
        let peers = Peers::default();
        let raft = Raft::new(
            id,
            Arc::new(config.validate()?),
            peers.clone(),
            storage.clone(),
            storage.clone(),
        )
        .await?;

        if bootstrap && !raft.is_initialized().await? {
            storage.set_cluster_id(Uuid::new_v4()).await?;
            raft.initialize(BTreeMap::from([(id, member.clone())]))
                .await?;
        }

        let node = Arc::new(Self {
            id,
            storage,
            peers,
            raft,
            member,
            key,
            membership_change: AsyncMutex::default(),
            dialed: Mutex::default(),
            status: StatusService::new(id, health),
        });
        tokio::spawn(node.clone().connect_to_members());
        Ok(node)
    }

    pub fn node_id(&self) -> &str {
        &self.member.node_id
    }

    /// Also true for this node itself.
    pub(crate) fn is_connected(&self, id: RaftId) -> bool {
        self.id == id || self.peers.get(id).is_some()
    }

    /// Joins the cluster, and accepts connections from other nodes. Ends only if something failed.
    pub async fn run(self: &Arc<Self>, listener: &TcpListener) -> Result<(), BoxError> {
        tokio::select! {
            // As text, because the program prints the debug output of the error when it ends.
            Err(error) = self.clone().join_cluster() => Err(error.to_string().into()),
            // Nothing works anymore, and only a restart can help.
            error = self.raft_stopped() => Err(format!("Raft has stopped: {error}").into()),
            () = self.clone().accept_connections(listener) => Ok(()),
            () = self.refresh_status(REFRESH_INTERVAL) => Ok(()),
        }
    }

    /// Reads the key-value pairs as this node knows it, which can lag behind the leader.
    pub(crate) async fn read<T: Send + 'static>(
        &self,
        action: impl FnOnce(&Connection) -> Result<T, BoxError> + Send + 'static,
    ) -> io::Result<T> {
        self.storage.read(action).await
    }

    /// Stores a snapshot of all key-value pairs that were applied. Usually this happens by itself.
    pub async fn create_snapshot(&self) -> Result<(), BoxError> {
        let mut metrics = self.raft.metrics();
        let applied = self.metrics().last_applied;
        self.raft.trigger().snapshot().await?;
        while self.metrics().snapshot < applied {
            metrics.changed().await?;
        }
        Ok(())
    }

    /// Why Raft does not work anymore, e.g. because the storage failed.
    pub(super) fn raft_error(&self) -> Option<String> {
        let state = self.metrics().running_state;
        state.err().map(|error| error.to_string())
    }

    /// Returns once Raft does not work anymore. It never starts again by itself.
    pub(super) async fn raft_stopped(&self) -> String {
        let mut metrics = self.raft.metrics();
        loop {
            if let Some(error) = self.raft_error() {
                return error;
            }
            if metrics.changed().await.is_err() {
                return self.raft_error().unwrap_or_else(|| "unknown reason".into());
            }
        }
    }

    /// The node ID that belongs to an ID used by Raft.
    pub(crate) fn node_id_of(&self, id: RaftId) -> String {
        let membership = self.metrics().membership_config;
        match membership.get_node(&id) {
            Some(member) => member.node_id.clone(),
            None => match self.peers.get(id) {
                Some(peer) => peer.info.node_id.clone(),
                None => id.to_string(),
            },
        }
    }

    pub(crate) fn metrics(&self) -> RaftMetrics<TypeConfig> {
        self.raft.metrics().borrow_watched().clone()
    }

    /// The cluster as this node sees it, without asking others.
    pub fn status(&self) -> ClusterStatus {
        let metrics = self.metrics();
        let membership = &metrics.membership_config;
        let members = membership.nodes().map(|(id, member)| MemberStatus {
            id: self.node_id_of(*id),
            address: member.address.clone(),
            voter: membership.voter_ids().any(|voter| voter == *id),
            connected: self.is_connected(*id),
        });
        ClusterStatus {
            id: self.node_id().to_string(),
            leader: metrics.current_leader.map(|id| self.node_id_of(id)),
            term: metrics.current_term,
            last_applied: metrics.last_applied.map(|log_id| log_id.index()),
            members: members.collect(),
        }
    }

    /// The state of this node as it sees it, without asking others.
    pub(super) fn raft_state(&self) -> RaftState {
        let metrics = self.metrics();
        RaftState {
            role: format!("{:?}", metrics.state).to_lowercase(),
            term: metrics.current_term,
            leader: metrics.current_leader,
            last_log_index: metrics.last_log_index,
            last_applied: metrics.last_applied.map(|log_id| log_id.index()),
            connected_to: self.peers.all().iter().map(|peer| peer.info.id).collect(),
        }
    }
}
