//! The details of the health of the module (CODE-2).

use schemars::JsonSchema;
use serde::Serialize;

#[derive(Serialize, JsonSchema)]
pub(crate) struct GroceryDetails {
    /// How many lists all users have together, null if this is not known.
    pub(crate) lists: Option<u64>,
    /// How many photos are stored, null if this is not known.
    pub(crate) photos: Option<u64>,
    /// Why the lists can not be read.
    pub(crate) error: Option<String>,
}
