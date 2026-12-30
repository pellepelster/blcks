//! The API types of the logins (CODE-2).

use std::collections::BTreeMap;

use blcks_authentication::{LoginAnswer, LoginField, LoginInfo, LoginStep, Token};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use zeroize::Zeroizing;

#[derive(Serialize, JsonSchema)]
pub(in crate::endpoints) struct LoginResponse {
    /// Unique among all logins.
    id: String,
    /// Where the API offers it, below the version, e.g. `login/admin-token`.
    path: String,
    /// Shown to those who can choose between several ways to log in.
    name: &'static str,
}

impl From<LoginInfo> for LoginResponse {
    fn from(login: LoginInfo) -> Self {
        Self {
            id: login.id,
            path: login.path,
            name: login.name,
        }
    }
}

/// What has to be done to log in.
#[derive(Serialize, JsonSchema)]
#[serde(tag = "type", rename_all = "snake_case")]
pub(in crate::endpoints) enum LoginStepResponse {
    /// Fill in all fields. The answer has their values by their names.
    Form {
        /// Shown to the user, null if the fields explain themselves.
        message: Option<String>,
        fields: Vec<LoginFieldResponse>,
        /// Tells which login this belongs to. If it is not null, the answer must have it as `state`.
        state: Option<String>,
    },
}

impl From<LoginStep> for LoginStepResponse {
    fn from(step: LoginStep) -> Self {
        match step {
            LoginStep::Form {
                message,
                fields,
                state,
            } => Self::Form {
                message,
                fields: fields.into_iter().map(Into::into).collect(),
                state,
            },
        }
    }
}

#[derive(Serialize, JsonSchema)]
pub(in crate::endpoints) struct LoginFieldResponse {
    name: String,
    /// Shown to the user.
    label: String,
    /// Must not be visible while it is entered.
    secret: bool,
}

impl From<LoginField> for LoginFieldResponse {
    fn from(field: LoginField) -> Self {
        Self {
            name: field.name,
            label: field.label,
            secret: field.secret,
        }
    }
}

/// The values are erased when they are dropped.
#[derive(Deserialize, JsonSchema)]
#[serde(transparent)]
pub(in crate::endpoints) struct LoginRequest(
    #[schemars(with = "BTreeMap<String, String>")] BTreeMap<String, Zeroizing<String>>,
);

impl From<LoginRequest> for LoginAnswer {
    fn from(answer: LoginRequest) -> Self {
        answer.0.into()
    }
}

#[derive(Serialize, JsonSchema)]
pub(in crate::endpoints) struct TokenResponse<'a> {
    /// Has to be sent with all other requests, as `Authorization: Bearer <token>`.
    token: &'a str,
    /// Null if it does not expire.
    expires_in_seconds: Option<u64>,
}

impl<'a> TokenResponse<'a> {
    pub(in crate::endpoints) fn of(token: &'a Token) -> Self {
        Self {
            token: &token.value,
            expires_in_seconds: token.expires_in.map(|duration| duration.as_secs()),
        }
    }
}

#[derive(Serialize, JsonSchema)]
#[serde(untagged)]
pub(super) enum LoginResultResponse<'a> {
    Finished(TokenResponse<'a>),
    Next(LoginStepResponse),
}

#[derive(Deserialize, JsonSchema)]
#[serde(deny_unknown_fields)]
pub(in crate::endpoints) struct AppLoginRequest {
    /// From `/v1/session/app/code`.
    #[schemars(with = "String")]
    pub(super) code: Zeroizing<String>,
}
