//! Replicates changes to all nodes of a cluster, without knowing what they mean.

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

mod connections;
mod handshakes;
pub mod health;
mod membership;
pub mod model;
mod network;
mod node;
mod state;
mod status;
mod storage;
#[cfg(test)]
mod test_state;
#[cfg(test)]
mod tests;

pub use self::network::transport::PreSharedKey;
pub use self::node::{Node, WriteError};
pub use self::state::{Outcome, Payload, ReplicatedState};
pub use self::status::NodeStatus;
pub use self::storage::Storage;
