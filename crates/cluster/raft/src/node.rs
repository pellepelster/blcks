//! A member of the cluster.

use std::collections::{BTreeMap, HashMap};
use std::io;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use blcks_core::NodeHealth;
use blcks_module::BoxError;
use openraft::async_runtime::WatchReceiver;
use openraft::errors::{ClientWriteError, RaftError};
use openraft::raft::AppendError;
use openraft::{Config, Raft, RaftMetrics, Snapshot};
use rusqlite::Connection;
use serde_json::{Value, json};
use tokio::net::TcpListener;
use tokio::sync::Mutex as AsyncMutex;
use tokio::time::timeout;
use uuid::Uuid;

use crate::model::{Member, PeerAddress, RaftId, TypeConfig};
use crate::network::transport::PreSharedKey;
use crate::network::{Peers, RaftState, Request, Response};
use crate::payload::Payload;
use crate::status::{self, StatusService};
use crate::storage::Storage;

pub(super) const JOIN_TIMEOUT: Duration = Duration::from_secs(30);
const WRITE_TIMEOUT: Duration = Duration::from_secs(10);

#[derive(Debug, thiserror::Error)]
pub enum WriteError {
    #[error("there is currently no reachable leader")]
    NoLeader,
    #[error("no majority confirmed the change, it may or may not be applied later")]
    Unconfirmed,
    #[error("{0}")]
    Failed(String),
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
            () = self.refresh_status(status::REFRESH_INTERVAL) => Ok(()),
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
    pub fn status(&self) -> Value {
        let metrics = self.metrics();
        let membership = &metrics.membership_config;
        let members: Vec<_> = membership
            .nodes()
            .map(|(id, member)| {
                json!({
                    "id": self.node_id_of(*id),
                    "address": member.address,
                    "voter": membership.voter_ids().any(|voter| voter == *id),
                    "connected": self.is_connected(*id),
                })
            })
            .collect();
        json!({
            "id": self.node_id(),
            "leader": metrics.current_leader.map(|id| self.node_id_of(id)),
            "term": metrics.current_term,
            "last_applied": metrics.last_applied.map(|log_id| log_id.index()),
            "members": members,
        })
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

    /// Applies a change on all nodes, returns once a majority has stored it.
    pub(crate) async fn write(&self, change: Payload) -> Result<(), WriteError> {
        let write = async {
            let leader = match self.raft.client_write(change.clone()).await {
                Ok(_) => return Ok(()),
                Err(RaftError::APIError(ClientWriteError::ForwardToLeader(forward))) => {
                    forward.leader_id
                }
                Err(error) => return Err(write_error(error)),
            };
            let leader = leader
                .and_then(|id| self.peers.get(id))
                .ok_or(WriteError::NoLeader)?;
            match leader.request(Request::Write(change)).await {
                Ok(Response::Written) => Ok(()),
                Ok(Response::NoLeader) => Err(WriteError::NoLeader),
                Ok(Response::Unconfirmed) => Err(WriteError::Unconfirmed),
                Ok(Response::Error(error)) => Err(WriteError::Failed(error)),
                Ok(_) => Err(WriteError::Failed("unexpected response".to_string())),
                Err(_) => Err(WriteError::Unconfirmed),
            }
        };
        timeout(WRITE_TIMEOUT, write)
            .await
            .unwrap_or(Err(WriteError::Unconfirmed))
    }

    pub(super) async fn handle(&self, request: Request) -> Response {
        let result: Result<Response, BoxError> = async {
            Ok(match request {
                Request::Append(rpc) => match self.raft.append_entries(rpc).await? {
                    Ok(log_id) => Response::Appended(log_id),
                    Err(AppendError::Conflict { log_id, .. }) => Response::AppendConflict(log_id),
                    Err(AppendError::HigherVote(vote)) => Response::HigherVote(vote),
                },
                Request::Vote(rpc) => Response::Vote(self.raft.vote(rpc).await?),
                Request::PreVote(rpc) => Response::Vote(self.raft.pre_vote(rpc).await?),
                Request::InstallSnapshot { vote, meta, data } => {
                    let snapshot = Snapshot {
                        meta,
                        snapshot: data,
                    };
                    let response = self.raft.install_full_snapshot(vote, snapshot).await?;
                    Response::SnapshotInstalled(response)
                }
                Request::Join {
                    id,
                    cluster_id,
                    member,
                } => timeout(JOIN_TIMEOUT, self.add_member(id, cluster_id, member)).await??,
                Request::Write(change) => {
                    let result = self.raft.client_write(change).await;
                    match result.map_err(write_error) {
                        Ok(_) => Response::Written,
                        Err(WriteError::NoLeader) => Response::NoLeader,
                        Err(WriteError::Unconfirmed) => Response::Unconfirmed,
                        Err(WriteError::Failed(error)) => Response::Error(error),
                    }
                }
                Request::Health => Response::Health(self.raft_state()),
                Request::Status { nodes } => Response::Status(self.status.answer(&nodes)),
            })
        }
        .await;
        result.unwrap_or_else(|error| Response::Error(error.to_string()))
    }
}

/// Only tells that a change failed if it is certain that it is never applied.
fn write_error(error: RaftError<TypeConfig, ClientWriteError<TypeConfig>>) -> WriteError {
    match error {
        RaftError::APIError(ClientWriteError::ForwardToLeader(_)) => WriteError::NoLeader,
        // The change was already in the log. Another leader could have it too, and confirm it.
        RaftError::APIError(ClientWriteError::LogEntryDiscarded(_)) | RaftError::Fatal(_) => {
            WriteError::Unconfirmed
        }
        RaftError::APIError(error) => WriteError::Failed(error.to_string()),
    }
}

#[cfg(test)]
mod tests {
    use openraft::errors::{EmptyMembership, Fatal, ForwardToLeader};

    use super::*;

    #[test]
    fn a_change_that_could_still_be_applied_has_not_failed() {
        let error = |error| write_error(RaftError::APIError(error));
        let forward = ForwardToLeader::empty;
        let not_written = error(ClientWriteError::ForwardToLeader(forward()));
        assert!(matches!(not_written, WriteError::NoLeader));
        let discarded = error(ClientWriteError::LogEntryDiscarded(forward()));
        assert!(matches!(discarded, WriteError::Unconfirmed));
        let stopped = write_error(RaftError::Fatal(Fatal::Stopped));
        assert!(matches!(stopped, WriteError::Unconfirmed));
        let rejected = error(ClientWriteError::ChangeMembershipError(
            EmptyMembership {}.into(),
        ));
        assert!(matches!(rejected, WriteError::Failed(_)));
    }
}
