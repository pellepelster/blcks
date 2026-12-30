//! Replicates key-value pairs to all nodes of a cluster.

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

mod constants;
mod health;
mod key_value;
mod model;
mod network;
mod node;
mod storage;
#[cfg(test)]
mod tests;

pub use self::health::{NetworkHealth, NodeStatus};
pub use self::key_value::{KeyValueList, KeyValueStore};
pub use self::model::{Member, PeerAddress, parse_node_id};
pub use self::network::transport::PreSharedKey;
pub use self::node::{ClusterStatus, MemberStatus, Node, WriteError};
pub use self::storage::Storage;
