//! What a module has to provide to authenticate the sender of requests.

use std::collections::BTreeMap;
use std::net::IpAddr;

use async_trait::async_trait;
use blcks_module::{Module, ModuleGroup};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use zeroize::Zeroizing;

use crate::principal::Principal;
use crate::token::Token;

/// The group of all authentication modules (MODULE-5).
pub const LOGIN: ModuleGroup = ModuleGroup::new("login");

/// Authenticates users in one way. It lets them log in and creates their tokens, and it knows who a token
/// belongs to when it is used. Nothing else knows what a token means. Its name is shown to those who can
/// choose between several ways.
///
/// Everybody who reaches the node can call all of this, and at the same time.
#[async_trait]
pub trait AuthenticationModule: Module {
    /// Tells what is needed to log in.
    async fn begin_login(&self) -> Result<LoginStep, LoginError>;

    /// Checks the answer to the last step. Returns a token, or the next step if something is still
    /// needed. `client` is only good to limit how much one of them can do: several people can have the same
    /// one.
    async fn complete_login(
        &self,
        client: IpAddr,
        answer: LoginAnswer,
    ) -> Result<LoginProgress, LoginError>;

    /// Tells who a token belongs to. Called for each request, also with tokens of other modules. So it
    /// has to be fast, and must not reveal through its duration how much of a token is correct.
    async fn authenticate(&self, token: &[u8]) -> Result<Principal, LoginError>;

    /// Starts a session of an app, for whom the token belongs to (SECURITY-1). Rejected if the token is one of
    /// another module, or can not be used for this. By default, none can.
    async fn start_app_session(&self, _token: &[u8]) -> Result<Token, LoginError> {
        Err(LoginError::Rejected)
    }

    /// Ends the session of a token, which can belong to another module. By default, tokens stay valid
    /// until they expire. Fails if other nodes, or this one after a restart, possibly still accept it.
    async fn end_session(&self, _token: &[u8]) -> Result<(), LoginError> {
        Ok(())
    }
}

/// What an answer has led to.
#[derive(PartialEq, Eq)]
pub enum LoginProgress {
    Finished(Token),
    Next(LoginStep),
}

/// The name that an answer has the state of its step by. No field can have it.
pub const STATE: &str = "state";

/// What has to be done to log in.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, JsonSchema)]
#[serde(tag = "type", rename_all = "snake_case")]
pub enum LoginStep {
    /// Fill in all fields. The answer has their values by their names.
    Form {
        /// Shown to the user, null if the fields explain themselves.
        message: Option<String>,
        fields: Vec<LoginField>,
        /// Tells which login this belongs to. If it is not null, the answer must have it as `state`.
        state: Option<String>,
    },
}

impl LoginStep {
    /// The only step of a login.
    pub fn form(fields: Vec<LoginField>) -> Self {
        Self::Form {
            message: None,
            fields,
            state: None,
        }
    }
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, JsonSchema)]
pub struct LoginField {
    pub name: String,
    /// Shown to the user.
    pub label: String,
    /// Must not be visible while it is entered.
    pub secret: bool,
}

/// The values are erased when they are dropped.
#[derive(Deserialize, JsonSchema)]
#[serde(transparent)]
pub struct LoginAnswer(
    #[schemars(with = "BTreeMap<String, String>")] BTreeMap<String, Zeroizing<String>>,
);

impl LoginAnswer {
    pub fn get(&self, name: &str) -> Option<&str> {
        self.0.get(name).map(|value| value.as_str())
    }
}

impl<const N: usize> From<[(&str, &str); N]> for LoginAnswer {
    fn from(values: [(&str, &str); N]) -> Self {
        let values = values.map(|(name, value)| (name.to_string(), value.to_string().into()));
        Self(values.into())
    }
}

/// Never tells more, because it could help an attacker.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum LoginError {
    /// The answer is wrong or incomplete, or the token is not accepted.
    Rejected,
    /// It can not be checked right now.
    Unavailable,
}
