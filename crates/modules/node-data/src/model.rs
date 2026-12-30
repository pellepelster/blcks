//! The details of the health of the module (CODE-2).

use schemars::JsonSchema;
use serde::Serialize;

// The web app shows the units that the names end with.
/// Null if it is not known (yet).
#[derive(Debug, Default, Serialize, JsonSchema)]
#[schemars(rename = "NodeDataDetails")]
pub(crate) struct Details {
    /// In the data directory and all directories below it.
    pub(crate) files: Option<u64>,
    /// What these files take up on the disk.
    pub(crate) used_bytes: Option<u64>,
    /// Left on the file system of the data directory.
    pub(crate) free_bytes: Option<u64>,
    /// What could not be measured.
    pub(crate) error: Option<String>,
}
