//! The API types of the settings (API-13).

use blcks_problem::{Language, Problem};
use blcks_settings::{Choice, Setting, SettingType, Settings};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};

use blcks_endpoint::ApiErrorMessage;

/// The configuration that a module has, without the values.
#[derive(Clone, Serialize, JsonSchema)]
pub(crate) struct ConfigurationResponse {
    /// The key of the module.
    pub(super) id: String,
    /// The values are at `/v1/<path>/admin/configuration`.
    pub(super) path: String,
    pub(super) name: &'static str,
    pub(super) description: &'static str,
    /// Turns the whole module on or off. Null if the module is always on.
    pub(super) enabled: Option<SettingResponse>,
    /// All others.
    pub(super) settings: Vec<SettingResponse>,
}

/// The settings that each user of a module has for themselves, without their values.
#[derive(Serialize, JsonSchema)]
pub(in crate::endpoints) struct UserSettingsResponse {
    /// The key of the module.
    pub(super) id: String,
    /// The own values are at `/v1/<path>/settings`.
    pub(super) path: String,
    pub(super) name: &'static str,
    pub(super) description: &'static str,
    pub(super) settings: Vec<SettingResponse>,
}

#[derive(Clone, Serialize, JsonSchema)]
pub(crate) struct SettingResponse {
    /// Never changes, because the stored value is found by it.
    name: &'static str,
    label: &'static str,
    description: &'static str,
    #[serde(flatten)]
    setting_type: SettingTypeResponse,
}

impl SettingResponse {
    pub(super) fn of_all(settings: &[&'static Setting]) -> Vec<Self> {
        settings.iter().copied().map(Self::from).collect()
    }
}

impl From<&'static Setting> for SettingResponse {
    fn from(setting: &'static Setting) -> Self {
        Self {
            name: setting.name().as_str(),
            label: setting.label(),
            description: setting.description(),
            setting_type: setting.setting_type().into(),
        }
    }
}

#[derive(Clone, Serialize, JsonSchema)]
#[serde(tag = "type", rename_all = "snake_case")]
enum SettingTypeResponse {
    /// On or off.
    Switch { default: bool },
    /// A single line.
    Text {
        default: &'static str,
        /// In characters.
        max_length: usize,
        /// Can only be changed, but not read.
        secret: bool,
    },
    /// One of several texts.
    Choice {
        default: &'static str,
        choices: Vec<ChoiceResponse>,
    },
}

impl From<&'static SettingType> for SettingTypeResponse {
    fn from(setting_type: &'static SettingType) -> Self {
        match *setting_type {
            SettingType::Switch { default } => Self::Switch { default },
            SettingType::Text {
                default,
                max_length,
                secret,
            } => Self::Text {
                default,
                max_length,
                secret,
            },
            SettingType::Choice { default, choices } => Self::Choice {
                default,
                choices: choices.iter().map(ChoiceResponse::from).collect(),
            },
        }
    }
}

#[derive(Clone, Serialize, JsonSchema)]
struct ChoiceResponse {
    value: &'static str,
    label: &'static str,
}

impl From<&Choice> for ChoiceResponse {
    fn from(choice: &Choice) -> Self {
        Self {
            value: choice.value,
            label: choice.label,
        }
    }
}

#[derive(Serialize, JsonSchema)]
pub(in crate::endpoints) struct SettingsResponse {
    /// By the names of the settings: true or false for a switch, otherwise a text.
    values: Map<String, Value>,
    /// Whether a secret setting has a value, by the names of the settings. The values are never sent.
    secrets: Map<String, Value>,
    /// Warnings about the new values, which were saved. Missing if there are none.
    #[serde(skip_serializing_if = "Vec::is_empty")]
    errors: Vec<ApiErrorMessage>,
}

impl SettingsResponse {
    pub(super) fn new(described: &[&Setting], settings: &Settings) -> Self {
        Self {
            values: settings.public(described),
            secrets: settings.secrets(described),
            errors: Vec::new(),
        }
    }

    pub(super) fn with_warnings(mut self, warnings: &[Problem], language: Language) -> Self {
        let warnings = warnings.iter();
        self.errors = warnings
            .map(|problem| ApiErrorMessage::new(problem, language))
            .collect();
        self
    }
}

#[derive(Deserialize, JsonSchema)]
#[serde(deny_unknown_fields)]
pub(in crate::endpoints) struct SettingsRequest {
    /// By the names of the settings, also of secret ones. All others stay the same. An empty text removes
    /// a secret.
    pub(super) values: Map<String, Value>,
}
