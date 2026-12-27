//! Replicates key-value pairs to all nodes of a cluster.

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

mod connections;
mod handshakes;
mod health;
mod key_value;
mod membership;
mod model;
mod network;
mod node;
mod payload;
mod status;
mod storage;
#[cfg(test)]
mod tests;

pub use self::key_value::KeyValueStore;
pub use self::model::{Member, PeerAddress, parse_node_id};
pub use self::network::transport::PreSharedKey;
pub use self::node::{Node, WriteError};
pub use self::status::NodeStatus;
pub use self::storage::Storage;
