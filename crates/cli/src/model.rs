//! What the CLI sends to the API, and the parts of the answers that it shows (CODE-2). A test compares them with
//! `openapi.json`.

use std::collections::BTreeMap;

#[cfg(test)]
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};

#[derive(Deserialize)]
#[cfg_attr(test, derive(JsonSchema))]
pub(crate) struct ApiErrors {
    pub(crate) errors: Vec<ApiError>,
}

#[derive(Deserialize)]
#[cfg_attr(test, derive(JsonSchema))]
pub(crate) struct ApiError {
    pub(crate) code: String,
    pub(crate) message: String,
    pub(crate) field: Option<String>,
}

#[derive(Deserialize)]
#[cfg_attr(test, derive(JsonSchema))]
pub(crate) struct Session {
    pub(crate) name: String,
    pub(crate) role: String,
}

#[derive(Deserialize)]
#[cfg_attr(test, derive(JsonSchema))]
pub(crate) struct ClusterHealth {
    pub(crate) status: String,
    pub(crate) nodes: Vec<NodeHealth>,
}

#[derive(Deserialize)]
#[cfg_attr(test, derive(JsonSchema))]
pub(crate) struct NodeHealth {
    pub(crate) id: String,
    pub(crate) status: String,
    pub(crate) error: Option<String>,
    pub(crate) modules: BTreeMap<String, ModuleHealth>,
}

#[derive(Deserialize)]
#[cfg_attr(test, derive(JsonSchema))]
pub(crate) struct ModuleHealth {
    pub(crate) status: String,
    pub(crate) enabled: Option<bool>,
    pub(crate) details: Value,
}

#[derive(Deserialize)]
#[cfg_attr(test, derive(JsonSchema))]
pub(crate) struct ClusterStatus {
    pub(crate) id: String,
    pub(crate) leader: Option<String>,
    pub(crate) members: Vec<Member>,
}

#[derive(Deserialize)]
#[cfg_attr(test, derive(JsonSchema))]
pub(crate) struct Member {
    pub(crate) id: String,
    pub(crate) address: Option<String>,
    pub(crate) voter: bool,
    pub(crate) connected: bool,
}

#[derive(Deserialize)]
#[cfg_attr(test, derive(JsonSchema))]
pub(crate) struct User {
    pub(crate) id: String,
    pub(crate) email: String,
    pub(crate) name: Option<String>,
    pub(crate) added: String,
}

#[derive(Serialize)]
#[cfg_attr(test, derive(JsonSchema))]
pub(crate) struct NewUser {
    pub(crate) email: String,
    /// Empty if the user has none.
    pub(crate) name: String,
}

/// The details of the health of the module for HTTPS.
#[derive(Deserialize)]
#[cfg_attr(test, derive(JsonSchema))]
pub(crate) struct AcmeDetails {
    pub(crate) domain: Option<String>,
    /// Missing until there is a certificate.
    pub(crate) valid_until: Option<String>,
    pub(crate) error: Option<String>,
}

/// What can be changed of a module.
#[derive(Deserialize)]
#[cfg_attr(test, derive(JsonSchema))]
pub(crate) struct Configuration {
    pub(crate) path: String,
    /// The off switch.
    pub(crate) enabled: Option<Setting>,
    pub(crate) settings: Vec<Setting>,
}

#[derive(Deserialize)]
#[cfg_attr(test, derive(JsonSchema))]
pub(crate) struct Setting {
    pub(crate) name: String,
    pub(crate) label: String,
    #[serde(flatten)]
    pub(crate) setting_type: SettingType,
}

#[derive(Deserialize)]
#[cfg_attr(test, derive(JsonSchema))]
#[serde(tag = "type", rename_all = "snake_case")]
pub(crate) enum SettingType {
    Switch {},
    Text { secret: bool },
    Choice { choices: Vec<Choice> },
}

#[derive(Deserialize)]
#[cfg_attr(test, derive(JsonSchema))]
pub(crate) struct Choice {
    pub(crate) value: String,
}

#[derive(Deserialize)]
#[cfg_attr(test, derive(JsonSchema))]
pub(crate) struct Values {
    pub(crate) values: Map<String, Value>,
    /// Whether they have a value.
    pub(crate) secrets: Map<String, Value>,
    /// Warnings about new values.
    #[serde(default)]
    pub(crate) errors: Vec<ApiError>,
}

#[derive(Serialize)]
#[cfg_attr(test, derive(JsonSchema))]
pub(crate) struct NewValues {
    pub(crate) values: Map<String, Value>,
}
