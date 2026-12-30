//! The API types of the users (CODE-2).

use schemars::JsonSchema;
use serde::{Deserialize, Serialize};

use crate::User;

#[derive(Serialize, JsonSchema)]
pub(crate) struct UserResponse {
    /// Always the same for the same address.
    id: String,
    email: String,
    name: Option<String>,
    /// When the user was added, e.g. `2026-01-31T12:00:00Z`.
    added: String,
}

impl From<User> for UserResponse {
    fn from(user: User) -> Self {
        Self {
            id: user.id,
            email: user.email,
            name: user.name,
            added: user.added,
        }
    }
}

#[derive(Deserialize, JsonSchema)]
#[serde(deny_unknown_fields)]
pub(crate) struct UserRequest {
    /// Upper and lower case are the same.
    pub(super) email: String,
    /// Empty if the user has none.
    pub(super) name: String,
}
