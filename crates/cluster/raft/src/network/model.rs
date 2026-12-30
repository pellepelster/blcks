//! Messages between nodes, and what is told about a connection (CODE-2).

use std::collections::BTreeSet;
use std::fmt;

use openraft::alias::{LogIdOf, SnapshotMetaOf, VoteOf};
use openraft::raft::{AppendEntriesRequest, SnapshotResponse, VoteRequest, VoteResponse};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use uuid::Uuid;

use crate::health::StatusEntry;
use crate::key_value::Payload;
use crate::model::{Member, PeerAddress, RaftId, TypeConfig};

/// The versions of the messages between nodes that a node supports. A new one is needed whenever other
/// nodes would not understand a message, or would apply a change in another way.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
pub(crate) struct Versions {
    min: u32,
    max: u32,
}

impl Versions {
    pub(crate) const SUPPORTED: Self = Self { min: 2, max: 2 };

    fn have_common(self, other: Self) -> bool {
        self.min.max(other.min) <= self.max.min(other.max)
    }
}

impl fmt::Display for Versions {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "{} to {}", self.min, self.max)
    }
}

/// The only part of `Hello` that must never change, because it is read before the version is known.
#[derive(Deserialize)]
struct AnyHello {
    /// Missing before there were versions, which is version 0.
    #[serde(default)]
    versions: Versions,
}

#[derive(Debug, thiserror::Error)]
pub(crate) enum HelloError {
    #[error("invalid greeting")]
    Invalid,
    #[error(
        "peer uses an incompatible version of blcks. It supports the protocol versions {0}, and this \
         node {supported}",
        supported = Versions::SUPPORTED
    )]
    IncompatibleVersion(Versions),
}

/// First message in both directions.
#[derive(Serialize, Deserialize)]
pub(crate) struct Hello {
    pub(crate) versions: Versions,
    pub(crate) raft_id: RaftId,
    pub(crate) node_id: String,
    /// Not known yet by nodes that never joined a cluster.
    pub(crate) cluster_id: Option<Uuid>,
}

impl Hello {
    pub(crate) fn parse(message: &[u8]) -> Result<Self, HelloError> {
        let any: AnyHello = serde_json::from_slice(message).map_err(|_| HelloError::Invalid)?;
        if !Versions::SUPPORTED.have_common(any.versions) {
            return Err(HelloError::IncompatibleVersion(any.versions));
        }
        serde_json::from_slice(message).map_err(|_| HelloError::Invalid)
    }
}

#[derive(Serialize, Deserialize)]
pub(crate) enum Message {
    Request { id: u64, request: Request },
    Response { id: u64, response: Response },
    Heartbeat,
}

#[derive(Serialize, Deserialize)]
pub(crate) enum Request {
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
pub(crate) enum Response {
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
    Written,
    /// Another change came first, so nothing was changed.
    Changed,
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
pub(crate) struct RaftState {
    pub(crate) role: String,
    pub(crate) term: u64,
    pub(crate) leader: Option<RaftId>,
    pub(crate) last_log_index: Option<u64>,
    pub(crate) last_applied: Option<u64>,
    /// Connections that were lost silently are listed for up to 15 seconds.
    pub(crate) connected_to: BTreeSet<RaftId>,
}

#[derive(Clone, Copy, Debug, PartialEq, Serialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
pub(crate) enum Direction {
    /// Opened by this node.
    Outgoing,
    /// Opened by the peer.
    Incoming,
}

#[cfg(test)]
mod tests {
    use super::*;

    /// If this fails, older nodes can possibly not read it anymore.
    #[test]
    fn the_greeting_has_a_fixed_format() {
        let hello = concat!(
            r#"{"versions":{"min":2,"max":2},"raft_id":7,"node_id":"a","#,
            r#""cluster_id":"67e55044-10b1-426f-9247-bb680e5fe0c8"}"#
        );
        let parsed = Hello::parse(hello.as_bytes()).unwrap();
        assert_eq!(serde_json::to_string(&parsed).unwrap(), hello);
    }

    #[test]
    fn needs_a_common_version() {
        let versions = |min, max| Versions { min, max };
        for (other, expected) in [
            (versions(1, 1), false),
            (versions(2, 2), true),
            (versions(2, 4), true),
            (versions(4, 6), true),
            (versions(3, 3), true),
            (versions(5, 6), false),
        ] {
            assert_eq!(versions(2, 4).have_common(other), expected, "{other}");
            assert_eq!(other.have_common(versions(2, 4)), expected, "{other}");
        }
    }

    #[test]
    fn tells_an_incompatible_version_from_an_invalid_greeting() {
        // Everything else can be different in another version.
        for (hello, versions) in [
            (r#"{"versions":{"min":3,"max":4},"other":1}"#, "3 to 4"),
            (r#"{"raft_id":7,"node_id":"a","cluster_id":null}"#, "0 to 0"),
        ] {
            let error = Hello::parse(hello.as_bytes()).err().unwrap();
            assert!(matches!(error, HelloError::IncompatibleVersion(_)));
            let expected = format!("protocol versions {versions}, and this node 2 to 2");
            assert!(error.to_string().contains(&expected), "{error}");
        }
        for hello in ["", "1", r#"{"versions":{"min":1,"max":2}}"#] {
            let error = Hello::parse(hello.as_bytes()).err();
            assert!(matches!(error, Some(HelloError::Invalid)), "{hello}");
        }
    }
}
