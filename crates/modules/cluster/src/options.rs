//! The settings of the cluster module, and what can be wrong with them.

use std::net::SocketAddr;

use blcks_encryption::secret::Secret;
use blcks_raft::model::PeerAddress;

/// How the node takes part in its cluster.
pub struct ClusterOptions {
    /// The same for all nodes of the cluster. The stored data is encrypted with it as well.
    pub secret: Secret,
    /// Name of this node, unique within the cluster
    pub controller_id: String,
    /// Where other nodes can connect to. Without it, the node receives all data, but does not vote.
    pub advertise_address: Option<PeerAddress>,
    /// Address for connections from other nodes
    pub listen: SocketAddr,
    /// Starts a new cluster if the node does not belong to one yet.
    pub bootstrap: bool,
    /// Nodes to connect to for joining their cluster
    pub peers: Vec<PeerAddress>,
}

/// The node can neither start a new cluster nor join an existing one.
#[derive(Debug, thiserror::Error)]
#[error("this node does not belong to a cluster yet")]
pub struct NoCluster;
