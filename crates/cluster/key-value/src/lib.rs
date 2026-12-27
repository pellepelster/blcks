//! Key-value pairs that are the same on all nodes of a cluster.

mod state;
mod store;

pub use self::state::KeyValueState;
pub use self::store::KeyValueStore;
