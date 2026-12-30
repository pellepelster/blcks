//! Key-value pairs that are the same on all nodes of a cluster.

pub(crate) mod model;
pub(crate) mod state;
mod store;

pub(crate) use self::model::Payload;
pub use self::store::KeyValueStore;
