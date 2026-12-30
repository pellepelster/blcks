//! The API types of the cluster (API-13).

use blcks_raft::{ClusterStatus, MemberStatus};
use schemars::JsonSchema;
use serde::Serialize;

/// The cluster as a node sees it.
#[derive(Serialize, JsonSchema)]
pub(super) struct ClusterStatusResponse {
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
