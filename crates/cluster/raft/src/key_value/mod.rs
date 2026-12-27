//! Key-value pairs that are the same on all nodes of a cluster.

pub mod state;
mod store;

pub use self::store::KeyValueStore;
