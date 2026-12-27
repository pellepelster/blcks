//! Key-value pairs that are the same on all nodes of a cluster.

pub(crate) mod state;
mod store;

pub use self::store::KeyValueStore;
