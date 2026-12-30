//! Key-value pairs that are the same on all nodes of a cluster.

mod list;
pub(crate) mod model;
pub(crate) mod state;
mod store;

pub use self::list::KeyValueList;
pub(crate) use self::model::Payload;
pub use self::store::KeyValueStore;
