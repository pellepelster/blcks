//! The API types of the own session (CODE-2).

use blcks_authentication::{Principal, Role};
use schemars::JsonSchema;
use serde::Serialize;

#[derive(Serialize, JsonSchema)]
pub(in crate::endpoints) struct SessionResponse {
    /// Who is logged in, e.g. an email address.
    name: String,
    role: RoleResponse,
    /// Whether several people can use the token. Then it has no own settings.
    shared: bool,
}

impl From<Principal> for SessionResponse {
    fn from(principal: Principal) -> Self {
        Self {
            name: principal.name,
            role: principal.role.into(),
            shared: principal.shared,
        }
    }
}

/// Decides which permissions a principal has.
#[derive(Serialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
enum RoleResponse {
    /// Has all permissions.
    Admin,
    /// Only gets what is offered to users (MODULE-9).
    User,
}

impl From<Role> for RoleResponse {
    fn from(role: Role) -> Self {
        match role {
            Role::Admin => Self::Admin,
            Role::User => Self::User,
        }
    }
}

#[derive(Serialize, JsonSchema)]
pub(super) struct AppCodeResponse<'a> {
    /// The app sends it to `/v1/logins/app`.
    pub(super) code: &'a str,
    pub(super) expires_in_seconds: u64,
}

#[derive(Serialize, JsonSchema)]
pub(in crate::endpoints) struct AppCodeStatusResponse {
    /// Whether an app has logged in with it.
    pub(super) used: bool,
}
