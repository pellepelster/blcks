//! Key-value pairs that are the same on all nodes of a cluster.

mod payload;
pub(crate) mod state;
mod store;

pub(crate) use self::payload::Payload;
pub use self::store::KeyValueStore;
