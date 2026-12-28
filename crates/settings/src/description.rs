//! What settings there are, and which values they can have.

use std::collections::BTreeSet;

use schemars::JsonSchema;
use serde::Serialize;
use serde_json::Value;

use crate::{BoxError, check_id};

/// All settings of a module. Usually a `static`, so that the module can use its settings to read their
/// values.
#[derive(Debug)]
pub struct ModuleSettings {
    /// Shown above the settings.
    pub description: &'static str,
    /// The module gets no values while this one is off.
    pub switch: Option<&'static Setting>,
    /// In the order in which they are shown, with the switch.
    pub settings: &'static [&'static Setting],
}

#[derive(Debug, Serialize, JsonSchema)]
pub struct Setting {
    /// Never changes, because the stored value is found by it.
    pub(crate) name: &'static str,
    pub(crate) label: &'static str,
    description: &'static str,
    #[serde(flatten)]
    pub(crate) kind: SettingKind,
}

#[derive(Debug, Serialize, JsonSchema)]
#[serde(tag = "type", rename_all = "snake_case")]
pub enum SettingKind {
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
        choices: &'static [Choice],
    },
}

#[derive(Debug, Serialize, JsonSchema)]
pub struct Choice {
    pub value: &'static str,
    pub label: &'static str,
}

impl Setting {
    /// Panics if the name does not have the form of an ID (SYSTEM-1), so it does not compile if it is used
    /// for a constant.
    pub const fn new(
        name: &'static str,
        label: &'static str,
        description: &'static str,
        kind: SettingKind,
    ) -> Self {
        check_id(name);
        Self {
            name,
            label,
            description,
            kind,
        }
    }

    pub fn name(&self) -> &'static str {
        self.name
    }

    pub fn is_secret(&self) -> bool {
        matches!(self.kind, SettingKind::Text { secret: true, .. })
    }

    pub(crate) fn default(&self) -> Value {
        match self.kind {
            SettingKind::Switch { default } => default.into(),
            SettingKind::Text { default, .. } | SettingKind::Choice { default, .. } => {
                default.into()
            }
        }
    }

    /// The value as it is stored, or what is wrong with it.
    pub(crate) fn accept(&self, value: &Value) -> Result<Value, String> {
        match (&self.kind, value) {
            (SettingKind::Switch { .. }, Value::Bool(_)) => Ok(value.clone()),
            (SettingKind::Switch { .. }, _) => Err("it has to be true or false".to_string()),
            (SettingKind::Text { max_length, .. }, Value::String(text)) => {
                let text = text.trim();
                if text.chars().count() > *max_length {
                    return Err(format!("it can have at most {max_length} characters"));
                }
                if text.chars().any(char::is_control) {
                    return Err("it has to be a single line without control characters".to_string());
                }
                Ok(text.into())
            }
            (SettingKind::Choice { choices, .. }, Value::String(text)) => {
                let known = choices.iter().any(|choice| choice.value == text);
                (known.then(|| value.clone())).ok_or("it has to be one of the choices".to_string())
            }
            _ => Err("it has to be a text".to_string()),
        }
    }
}

impl ModuleSettings {
    /// Fails if the description contradicts itself.
    pub fn check(&self) -> Result<(), BoxError> {
        let mut names = BTreeSet::new();
        for setting in self.settings {
            let name = setting.name;
            if !names.insert(name) {
                return Err(format!("there is more than one setting {name}").into());
            }
            let default = setting.default();
            if setting.accept(&default).ok() != Some(default) {
                return Err(format!("the default of the setting {name} is not valid").into());
            }
            if setting.is_secret() && setting.default() != "" {
                return Err(
                    format!("the default of the secret setting {name} is not empty").into(),
                );
            }
        }
        if let Some(switch) = self.switch
            && !(matches!(switch.kind, SettingKind::Switch { .. }) && names.contains(switch.name))
        {
            return Err(
                format!("the setting {} is not a switch of the module", switch.name).into(),
            );
        }
        Ok(())
    }
}
