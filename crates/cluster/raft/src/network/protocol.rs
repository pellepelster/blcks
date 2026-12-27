//! Messages between nodes.

use std::collections::BTreeSet;

use openraft::alias::{LogIdOf, SnapshotMetaOf, VoteOf};
use openraft::raft::{AppendEntriesRequest, SnapshotResponse, VoteRequest, VoteResponse};
use serde::{Deserialize, Serialize};
use uuid::Uuid;

use crate::model::{Member, PeerAddress, RaftId, TypeConfig};
use crate::status::StatusEntry;
use crate::{Outcome, Payload};

/// First message in both directions.
#[derive(Serialize, Deserialize)]
pub struct Hello {
    pub raft_id: RaftId,
    pub node_id: String,
    /// Not known yet by nodes that never joined a cluster.
    pub cluster_id: Option<Uuid>,
}

#[derive(Serialize, Deserialize)]
pub enum Message {
    Request { id: u64, request: Request },
    Response { id: u64, response: Response },
    Heartbeat,
}

#[derive(Serialize, Deserialize)]
pub enum Request {
    Append(AppendEntriesRequest<TypeConfig>),
    Vote(VoteRequest<TypeConfig>),
    PreVote(VoteRequest<TypeConfig>),
    InstallSnapshot {
        vote: VoteOf<TypeConfig>,
        meta: SnapshotMetaOf<TypeConfig>,
        data: Payload,
    },
    Join {
        id: RaftId,
        /// Not known yet by nodes that never joined a cluster.
        cluster_id: Option<Uuid>,
        member: Member,
    },
    Write(Payload),
    Health,
    /// Asks for the last known health of these nodes.
    Status {
        nodes: Vec<RaftId>,
    },
}

#[derive(Serialize, Deserialize)]
pub enum Response {
    Appended(Option<LogIdOf<TypeConfig>>),
    AppendConflict(LogIdOf<TypeConfig>),
    HigherVote(VoteOf<TypeConfig>),
    Vote(VoteResponse<TypeConfig>),
    SnapshotInstalled(SnapshotResponse<TypeConfig>),
    /// The sender has to store the ID of the cluster, and ask again. So every member knows it.
    ClusterId(Uuid),
    Joined,
    /// Another member of the cluster has the same node ID.
    DuplicateNodeId,
    /// The sender has to ask the leader, which is one of these.
    NotLeader {
        members: Vec<PeerAddress>,
    },
    Written(Outcome),
    /// The sender has to find out who the leader is, and send the change again.
    NoLeader,
    /// The change may or may not be applied later.
    Unconfirmed,
    Health(RaftState),
    /// Without the nodes that the sender knows nothing about.
    Status(Vec<StatusEntry>),
    Error(String),
}

/// The state of a single node, as reported by itself.
#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct RaftState {
    pub role: String,
    pub term: u64,
    pub leader: Option<RaftId>,
    pub last_log_index: Option<u64>,
    pub last_applied: Option<u64>,
    /// Connections that were lost silently are listed for up to 15 seconds.
    pub connected_to: BTreeSet<RaftId>,
}
