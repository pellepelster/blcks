use blcks_raft::KeyValueStore;
use tempfile::TempDir;

use crate::testing;

/// Starts a node, and waits until its data can be changed.
pub(crate) async fn start(directory: &TempDir) -> KeyValueStore {
    testing::start(directory.path()).await.1
}
