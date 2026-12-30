//! The users of the cluster. An administrator adds them by their email address. The administrators
//! themselves are not in the list, because they are in the settings of the login by email.

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

mod api;
mod constants;
#[cfg(test)]
mod tests;
pub mod texts;

use std::io;
use std::sync::Arc;

use async_trait::async_trait;
use axum::Json;
use axum::extract::Path;
use axum::http::Method;
use blcks_authentication::{KnownUser, UserDirectory, account_id, parse_address};
use blcks_endpoint::{Endpoint, Permission};
use blcks_module::{BoxError, Health, HealthStatus, Module, ModuleId, ModuleType};
use blcks_module_cluster::{ModuleEntriesStore, RaftClusterModule, UserDataCleaner};
use blcks_problem::Problem;
use blcks_raft::WriteError;
use schemars::{JsonSchema, Schema, SchemaGenerator};
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};
use time::OffsetDateTime;
use time::format_description::well_known::Rfc3339;
use uuid::Uuid;

pub use self::constants::MAX_USERS;
use self::constants::{
    ACCOUNT_PATH, ACCOUNTS, ACCOUNTS_PATH, MAX_NAME_LENGTH, SESSIONS, SIGN_OUT_PATH, TYPE,
};

#[derive(Clone, Debug, PartialEq)]
pub struct User {
    /// Always the same for the same address.
    pub id: String,
    pub email: String,
    pub name: Option<String>,
    /// When the user was added, e.g. `2026-01-31T12:00:00Z`.
    pub added: String,
}

/// The value of an entry. Newer versions can have more, but these never change.
#[derive(Serialize, Deserialize)]
struct StoredUser {
    email: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    name: Option<String>,
    added: String,
    /// All sessions of the user end when this changes. Empty for users of older versions, until they are
    /// signed out. Never shown.
    #[serde(default)]
    sessions: String,
}

/// The messages never contain an address.
#[derive(Debug, thiserror::Error)]
pub enum AddError {
    /// Everything that is wrong with the values (API-5).
    #[error("the values are not valid")]
    Invalid(Vec<Problem>),
    #[error("There already is a user with this email address.")]
    Exists,
    #[error("There can be at most {MAX_USERS} users.")]
    Full,
    #[error(transparent)]
    NotRead(io::Error),
    #[error(transparent)]
    NotSaved(WriteError),
}

// MODULE-4: no addresses.
/// Null if it is not known.
#[derive(Default, Serialize, JsonSchema)]
#[schemars(rename = "UsersDetails")]
struct Details {
    users: Option<usize>,
    /// What does not work.
    error: Option<String>,
}

pub struct UsersModule {
    accounts: ModuleEntriesStore,
    data: UserDataCleaner,
}

impl UsersModule {
    pub fn new(cluster: &RaftClusterModule) -> Self {
        Self {
            accounts: cluster.entries_of(TYPE, ModuleId::DEFAULT, ACCOUNTS),
            data: cluster.user_data_cleaner(),
        }
    }

    /// All users as this node knows them, sorted by their address.
    pub async fn list(&self) -> io::Result<Vec<User>> {
        Ok(self.read().await?.0)
    }

    /// An empty name is the same as none.
    pub async fn add(&self, address: &str, name: &str) -> Result<User, AddError> {
        let email = parse_address(address);
        let mut problems = Vec::new();
        if email.is_none() {
            problems.push(Problem::from(&texts::INVALID_ADDRESS));
        }
        let name = name.trim();
        if name.chars().count() > MAX_NAME_LENGTH || name.chars().any(char::is_control) {
            problems.push(Problem::from(&texts::INVALID_NAME).with(MAX_NAME_LENGTH));
        }
        let Some(email) = email.filter(|_| problems.is_empty()) else {
            return Err(AddError::Invalid(problems));
        };
        let id = account_id(&email);
        let entries = self.accounts.list().await.map_err(AddError::NotRead)?;
        if entries.contains_key(&id) {
            return Err(AddError::Exists);
        }
        if entries.len() >= MAX_USERS {
            return Err(AddError::Full);
        }
        let name = (!name.is_empty()).then(|| name.to_string());
        let stored = StoredUser {
            email,
            name,
            added: now(),
            sessions: new_sessions(),
        };
        let value = serde_json::to_string(&stored).expect("it only has texts");
        match self.accounts.add(&id, value).await {
            Ok(()) => {}
            // Others were faster, or this node lags behind.
            Err(WriteError::Changed) => return Err(AddError::Exists),
            Err(error) => return Err(AddError::NotSaved(error)),
        }
        // Possibly some is left of a deleted user with the same address, e.g. because the node that deleted them
        // did not know all of it yet. Only now, because until then it could belong to a user that others have
        // added.
        if let Err(error) = self.data.delete_others(&id, &self.accounts).await {
            eprintln!("could not delete old data of a new user: {error}");
        }
        Ok(stored.with_id(id))
    }

    /// Also deletes all data of the modules about the user. Succeeds if there is no such user, so it can be tried again.
    pub async fn delete(&self, id: &str) -> Result<(), WriteError> {
        // First, so that the user can not change anything anymore.
        self.accounts.delete(id).await?;
        self.data.delete(id).await
    }

    /// Ends all sessions of a user on all nodes. Returns whether there is such a user.
    pub async fn sign_out(&self, id: &str) -> Result<bool, WriteError> {
        let sessions = new_sessions();
        let change = |stored: &str| {
            // Also has the fields that only newer versions know.
            let stored: Result<Map<String, Value>, _> = serde_json::from_str(stored);
            let mut stored = stored.map_err(|_| "the stored user is damaged".to_string())?;
            stored.insert(SESSIONS.to_string(), sessions.clone().into());
            Ok(Value::Object(stored).to_string())
        };
        self.accounts.update(id, change).await
    }

    /// The users, and how many entries are damaged.
    async fn read(&self) -> io::Result<(Vec<User>, usize)> {
        let entries = self.accounts.list().await?;
        let all = entries.len();
        let users = entries.into_iter().filter_map(|(id, value)| {
            let stored: StoredUser = serde_json::from_str(&value).ok()?;
            Some(stored.with_id(id))
        });
        let mut users: Vec<_> = users.collect();
        users.sort_by(|first, second| first.email.cmp(&second.email));
        let damaged = all - users.len();
        Ok((users, damaged))
    }
}

impl StoredUser {
    fn with_id(self, id: String) -> User {
        User {
            id,
            email: self.email,
            name: self.name,
            added: self.added,
        }
    }
}

/// Different each time.
fn new_sessions() -> String {
    Uuid::new_v4().simple().to_string()
}

/// In UTC, without fractions of a second.
fn now() -> String {
    let now = OffsetDateTime::now_utc();
    let now = now.replace_nanosecond(0).expect("zero is always valid");
    now.format(&Rfc3339).expect("the year has four digits")
}

#[async_trait]
impl UserDirectory for UsersModule {
    async fn find(&self, address: &str) -> Result<Option<KnownUser>, BoxError> {
        let id = account_id(address);
        let stored = self.accounts.get(&id).await?;
        // The health tells if it is damaged.
        let stored = stored.and_then(|stored| serde_json::from_str::<StoredUser>(&stored).ok());
        Ok(stored.map(|stored| KnownUser {
            id,
            sessions: stored.sessions,
        }))
    }
}

#[async_trait]
impl Module for UsersModule {
    fn module_type(&self) -> ModuleType {
        TYPE
    }

    fn name(&self) -> &'static str {
        "users"
    }

    async fn health(&self) -> Health {
        let mut details = Details::default();
        match self.read().await {
            Ok((users, damaged)) => {
                details.users = Some(users.len());
                if damaged > 0 {
                    details.error = Some(format!("{damaged} stored users are damaged"));
                }
            }
            Err(error) => details.error = Some(format!("could not read the users: {error}")),
        }
        let status = if details.error.is_none() {
            HealthStatus::Healthy
        } else {
            HealthStatus::Degraded
        };
        Health::new(status, details)
    }

    fn health_schema(&self, generator: &mut SchemaGenerator) -> Schema {
        generator.subschema_for::<Details>()
    }

    fn endpoints(self: Arc<Self>) -> Vec<Endpoint> {
        use Permission::{UsersRead, UsersWrite};
        use api::{describe_add, describe_delete, describe_list, describe_sign_out};
        let (first, second, third) = (self.clone(), self.clone(), self.clone());
        let list = move || api::list(first);
        let add = move |Json(user)| api::add(second, user);
        let delete = move |Path(id)| api::delete(third, id);
        let sign_out = move |Path(id)| api::sign_out(self, id);
        vec![
            Endpoint::new(Method::GET, ACCOUNTS_PATH, UsersRead, list, describe_list),
            Endpoint::new(Method::POST, ACCOUNTS_PATH, UsersWrite, add, describe_add),
            Endpoint::new(
                Method::DELETE,
                ACCOUNT_PATH,
                UsersWrite,
                delete,
                describe_delete,
            ),
            Endpoint::new(
                Method::POST,
                SIGN_OUT_PATH,
                UsersWrite,
                sign_out,
                describe_sign_out,
            ),
        ]
    }
}
