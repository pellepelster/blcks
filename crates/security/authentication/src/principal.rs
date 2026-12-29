//! What is known about the sender of a request, independent of the kind of its token.

use schemars::JsonSchema;
use serde::Serialize;

/// Allows one kind of access. None of them includes another one.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Permission {
    /// See who is logged in with the own token, and log out.
    OwnSession,
    /// Read and change the own settings of the modules, and no others.
    OwnSettings,
    /// Read the health and the status of the cluster and its nodes.
    HealthRead,
    /// Read the replicated data.
    DataRead,
    /// Change and delete the replicated data.
    DataWrite,
    /// Read the admin settings of the modules, but no secrets.
    SettingsRead,
    /// Change the admin settings of the modules.
    SettingsWrite,
    /// Read the list of the users.
    UsersRead,
    /// Add and delete users.
    UsersWrite,
    /// Read the lists of the list apps that the principal sees (LIST-2).
    ListsRead,
    /// Change these lists.
    ListsWrite,
    /// Give lists of deleted users to others (LIST-4).
    ListsAssign,
}

/// Decides which permissions a principal has.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
pub enum Role {
    /// Has all permissions.
    Admin,
    /// Only gets what is offered to users (MODULE-9).
    User,
}

impl Role {
    /// Has no default, so that each new permission has to be decided for each role.
    pub fn allows(self, permission: Permission) -> bool {
        match permission {
            Permission::OwnSession
            | Permission::OwnSettings
            | Permission::ListsRead
            | Permission::ListsWrite => match self {
                Self::Admin | Self::User => true,
            },
            Permission::HealthRead
            | Permission::DataRead
            | Permission::DataWrite
            | Permission::SettingsRead
            | Permission::SettingsWrite
            | Permission::UsersRead
            | Permission::UsersWrite
            | Permission::ListsAssign => match self {
                Self::Admin => true,
                Self::User => false,
            },
        }
    }
}

/// The authenticated sender of a request.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Principal {
    /// Never a secret, so it can be shown and logged. Always the same for the same principal.
    pub id: String,
    /// Only shown to the principal itself, e.g. the email address. Never logged.
    pub name: String,
    pub role: Role,
    /// Whether several people can use the same credentials. They have no own settings.
    pub shared: bool,
}

impl Principal {
    /// What the own settings belong to. `None` if they could belong to several people.
    pub fn account(&self) -> Option<&str> {
        (!self.shared).then_some(&*self.id)
    }
}
