//! How a node takes part in its cluster.

use std::net::SocketAddr;

use blcks_encryption::Secret;
use blcks_raft::PeerAddress;

/// How the node takes part in its cluster.
pub(crate) struct ClusterOptions {
    /// The same for all nodes of the cluster. The stored data is encrypted with it as well.
    pub(crate) secret: Secret,
    /// Name of this node, unique within the cluster
    pub(crate) controller_id: String,
    /// Where other nodes can connect to. Without it, the node receives all data, but does not vote.
    pub(crate) advertise_address: Option<PeerAddress>,
    /// Address for connections from other nodes
    pub(crate) listen: SocketAddr,
    /// Starts a new cluster if the node does not belong to one yet.
    pub(crate) bootstrap: bool,
    /// Nodes to connect to for joining their cluster
    pub(crate) peers: Vec<PeerAddress>,
}

/// The node can neither start a new cluster nor join an existing one.
#[derive(Debug, thiserror::Error)]
#[error("this node does not belong to a cluster yet")]
pub(crate) struct NoCluster;
