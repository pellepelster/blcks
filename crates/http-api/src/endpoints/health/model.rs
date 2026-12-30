//! The API types of the cluster and its health (API-13).

use std::collections::BTreeMap;

use blcks_core::ModuleHealth;
use blcks_module::HealthStatus;
use blcks_raft::{ClusterStatus, MemberStatus, NodeStatus};
use schemars::JsonSchema;
use serde::Serialize;
use serde_json::Value;

/// The cluster as a node sees it.
#[derive(Serialize, JsonSchema)]
pub(in crate::endpoints) struct ClusterStatusResponse {
    /// The node that answers.
    id: String,
    /// The node that all changes go through, null if there is none right now.
    leader: Option<String>,
    /// Increases with each election of a leader.
    term: u64,
    /// The last log entry that this node has applied.
    last_applied: Option<u64>,
    members: Vec<MemberResponse>,
}

impl From<ClusterStatus> for ClusterStatusResponse {
    fn from(status: ClusterStatus) -> Self {
        Self {
            id: status.id,
            leader: status.leader,
            term: status.term,
            last_applied: status.last_applied,
            members: status.members.into_iter().map(Into::into).collect(),
        }
    }
}

/// A node of the cluster.
#[derive(Serialize, JsonSchema)]
struct MemberResponse {
    id: String,
    /// Where other nodes can connect to, null if they can not.
    address: Option<String>,
    /// Whether its vote counts for elections and changes.
    voter: bool,
    /// Whether the node that answers is connected to it.
    connected: bool,
}

impl From<MemberStatus> for MemberResponse {
    fn from(member: MemberStatus) -> Self {
        Self {
            id: member.id,
            address: member.address.map(|address| address.as_str().to_string()),
            voter: member.voter,
            connected: member.connected,
        }
    }
}

#[derive(Serialize, JsonSchema)]
pub(in crate::endpoints) struct ClusterHealthResponse {
    /// The one of the node that answers, which also depends on the nodes that it can reach.
    status: HealthStatusResponse,
    /// All nodes of the cluster, as the node that answers last heard of them.
    nodes: Vec<NodeResponse>,
}

impl ClusterHealthResponse {
    pub(super) fn new(status: HealthStatus, nodes: Vec<NodeStatus>) -> Self {
        Self {
            status: status.into(),
            nodes: nodes.into_iter().map(Into::into).collect(),
        }
    }
}

/// The last known health of a node.
#[derive(Serialize, JsonSchema)]
pub(crate) struct NodeResponse {
    id: String,
    /// Whether it is the node that tells this.
    #[serde(rename = "self")]
    is_self: bool,
    /// The worst one of its modules, null if the node never answered.
    status: Option<HealthStatusResponse>,
    /// By the key of the module, e.g. its type, empty if the node never answered.
    modules: BTreeMap<String, ModuleHealthResponse>,
    age_seconds: Option<u64>,
    /// The node that passed on the report, if it did not come directly.
    via: Option<String>,
    /// Why there is no newer report.
    error: Option<String>,
}

impl From<NodeStatus> for NodeResponse {
    fn from(node: NodeStatus) -> Self {
        let modules = node.modules.into_iter();
        Self {
            id: node.id,
            is_self: node.is_self,
            status: node.status.map(Into::into),
            modules: modules.map(|(key, health)| (key, health.into())).collect(),
            age_seconds: node.age_seconds,
            via: node.via,
            error: node.error,
        }
    }
}

#[derive(Serialize, JsonSchema)]
pub(crate) struct ModuleHealthResponse {
    name: String,
    /// Null if the module can not be turned off (MODULE-8).
    enabled: Option<bool>,
    status: HealthStatusResponse,
    /// Different for each module. Never contains secrets or stored content.
    details: Value,
}

impl From<ModuleHealth> for ModuleHealthResponse {
    fn from(module: ModuleHealth) -> Self {
        Self {
            name: module.name,
            enabled: module.enabled,
            status: module.health.status.into(),
            details: module.health.details,
        }
    }
}

/// Ordered from the best to the worst.
#[derive(Serialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
pub(crate) enum HealthStatusResponse {
    Healthy,
    /// It works, but with limits.
    Degraded,
    Unavailable,
}

impl From<HealthStatus> for HealthStatusResponse {
    fn from(status: HealthStatus) -> Self {
        match status {
            HealthStatus::Healthy => Self::Healthy,
            HealthStatus::Degraded => Self::Degraded,
            HealthStatus::Unavailable => Self::Unavailable,
        }
    }
}
