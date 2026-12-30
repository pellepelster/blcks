//! What the module stores, and the details of its health (CODE-2).

use schemars::JsonSchema;
use serde::{Deserialize, Serialize};

/// The value of an entry. Newer versions can have more, but these never change.
#[derive(Serialize, Deserialize)]
pub(crate) struct StoredUser {
    pub(crate) email: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub(crate) name: Option<String>,
    pub(crate) added: String,
    /// All sessions of the user end when this changes. Empty for users of older versions, until they are
    /// signed out. Never shown.
    #[serde(default)]
    pub(crate) sessions: String,
}

// MODULE-4: no addresses.
/// Null if it is not known.
#[derive(Default, Serialize, JsonSchema)]
#[schemars(rename = "UsersDetails")]
pub(crate) struct Details {
    pub(crate) users: Option<usize>,
    /// What does not work.
    pub(crate) error: Option<String>,
}
