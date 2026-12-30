//! What is stored about a snapshot (CODE-2).

use openraft::Snapshot;
use openraft::alias::{SnapshotMetaOf, SnapshotOf};
use serde::{Deserialize, Serialize};

use crate::key_value::Payload;
use crate::model::TypeConfig;

#[derive(Serialize, Deserialize)]
pub(crate) struct StoredSnapshot {
    pub(crate) meta: SnapshotMetaOf<TypeConfig>,
    pub(crate) data: Payload,
}

impl From<StoredSnapshot> for SnapshotOf<TypeConfig, Payload> {
    fn from(stored: StoredSnapshot) -> Self {
        Snapshot {
            meta: stored.meta,
            snapshot: stored.data,
        }
    }
}
