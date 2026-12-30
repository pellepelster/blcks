//! What the modules store about users (CODE-2).

use serde::{Deserialize, Serialize};

/// Data that is only valid for some time.
#[derive(Serialize, Deserialize)]
pub(crate) struct Temporary {
    /// In seconds since 1970.
    pub(crate) expires_at: u64,
    /// `None` once it was used.
    pub(crate) value: Option<String>,
}
