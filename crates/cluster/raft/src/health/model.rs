//! What is told about the health of the cluster, and what the nodes send to each other about it (CODE-2).

use std::collections::BTreeSet;

use blcks_core::HealthReport;
use blcks_module::HealthStatus;
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use uuid::Uuid;

use crate::model::{PeerAddress, RaftId};
use crate::network::{Direction, RaftState};

#[derive(Debug, Serialize, JsonSchema)]
pub struct NetworkHealth {
    /// Healthy if everything is connected as expected, degraded if the cluster works, but some nodes
    /// or connections are down. If it is unavailable, changes are not possible, because there is no
    /// reachable leader or majority.
    pub(crate) status: HealthStatus,
    pub(crate) node_id: String,
    /// Null until the cluster was created.
    pub(crate) cluster_id: Option<Uuid>,
    pub(crate) leader: Option<String>,
    pub(crate) quorum: Quorum,
    pub(crate) nodes: Vec<NodeHealth>,
}

#[derive(Debug, PartialEq, Serialize, JsonSchema)]
pub(crate) struct Quorum {
    pub(crate) voters: usize,
    pub(crate) reachable_voters: usize,
    /// Whether the reachable voters are a majority.
    pub(crate) available: bool,
}

/// What the node that answers knows about another one, or about itself.
#[derive(Debug, Serialize, JsonSchema)]
pub(crate) struct NodeHealth {
    pub(crate) id: String,
    pub(crate) address: Option<PeerAddress>,
    pub(crate) voter: bool,
    pub(crate) reachability: Reachability,
    /// Nodes that are connected to this one, if it is only reachable indirectly.
    pub(crate) reachable_via: Vec<String>,
    pub(crate) connections: Vec<ConnectionHealth>,
    /// Only known for direct connections.
    pub(crate) round_trip_ms: Option<f64>,
    pub(crate) error: Option<String>,
    /// Only known for nodes that have answered.
    pub(crate) raft: Option<RaftHealth>,
    /// How many log entries the node still has to apply, compared to the most recent node.
    pub(crate) entries_behind: Option<u64>,
}

#[derive(Clone, Copy, Debug, PartialEq, Serialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
pub(crate) enum Reachability {
    /// The node that answers the request.
    #[serde(rename = "self")]
    Local,
    /// Has answered over a direct connection.
    Direct,
    /// Has no working connection to this node, but to one that this node can reach.
    Indirect,
    Unreachable,
}

#[derive(Debug, Serialize, JsonSchema)]
pub(crate) struct ConnectionHealth {
    pub(crate) direction: Direction,
    pub(crate) remote_address: String,
    pub(crate) connected_seconds: u64,
}

/// The state of Raft as a node reports it, with the names of the nodes.
#[derive(Debug, Serialize, JsonSchema)]
pub(crate) struct RaftHealth {
    pub(crate) role: String,
    pub(crate) term: u64,
    pub(crate) leader: Option<String>,
    pub(crate) last_log_index: Option<u64>,
    pub(crate) last_applied: Option<u64>,
    pub(crate) connected_to: BTreeSet<String>,
}

impl RaftHealth {
    pub(crate) fn new(state: RaftState, name: impl Fn(RaftId) -> String) -> Self {
        Self {
            role: state.role,
            term: state.term,
            leader: state.leader.map(&name),
            last_log_index: state.last_log_index,
            last_applied: state.last_applied,
            connected_to: state.connected_to.into_iter().map(name).collect(),
        }
    }
}

/// What a node knows about the health of a node, as it is sent to others.
#[derive(Clone, Debug, Serialize, Deserialize)]
pub(crate) struct StatusEntry {
    pub(crate) id: RaftId,
    pub(crate) report: HealthReport,
    /// Not a time of day, because the clocks of two nodes can differ.
    pub(crate) age_ms: u64,
    /// Why there is no newer report.
    pub(crate) error: Option<String>,
}
