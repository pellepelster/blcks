//! What is known about the sender of a request, independent of the kind of its token.

/// Allows one kind of access. None of them includes another one.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Permission {
    /// Read the health and the status of the cluster and its nodes.
    HealthRead,
    /// Read the replicated data.
    DataRead,
    /// Change and delete the replicated data.
    DataWrite,
    /// Read the settings of the modules, but no secrets.
    SettingsRead,
    /// Change the settings of the modules.
    SettingsWrite,
    /// Read the list of the users.
    UsersRead,
    /// Add and delete users.
    UsersWrite,
}

/// Decides which permissions a principal has.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Role {
    /// Has all permissions.
    Admin,
}

impl Role {
    pub fn allows(self, _permission: Permission) -> bool {
        match self {
            Self::Admin => true,
        }
    }
}

/// The authenticated sender of a request.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Principal {
    /// Never a secret, so it can be shown and logged.
    pub id: String,
    pub role: Role,
}
