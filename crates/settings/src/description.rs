//! What settings there are, and which values they can have.

use std::collections::BTreeSet;

use schemars::JsonSchema;
use serde::Serialize;
use serde_json::{Map, Value};

use crate::{BoxError, SettingChanges, SettingName};

/// The settings of a module, without the one that turns it off. Usually a `static`, so that the module can
/// use its settings to read their values.
#[derive(Debug)]
pub struct ModuleSettings {
    /// Shown above the settings.
    pub description: &'static str,
    /// In the order in which they are shown.
    pub settings: &'static [&'static Setting],
}

impl ModuleSettings {
    /// Fails if the description contradicts itself.
    pub fn check(&self) -> Result<(), BoxError> {
        // Only the one that turns off the module has this name (MODULE-8).
        let enabled = EnabledSetting::NAME;
        let mut names = BTreeSet::from([&enabled]);
        for setting in self.settings {
            let name = &setting.name;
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
        Ok(())
    }
}

#[derive(Debug, Serialize, JsonSchema)]
pub struct Setting {
    /// Never changes, because the stored value is found by it.
    pub(crate) name: SettingName,
    pub(crate) label: &'static str,
    description: &'static str,
    #[serde(flatten)]
    pub(crate) setting_type: SettingType,
}

#[derive(Debug, Serialize, JsonSchema)]
#[serde(tag = "type", rename_all = "snake_case")]
pub enum SettingType {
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
    /// Panics if the name does not have the form of an ID (NAMING-1), so it does not compile if it is used
    /// for a constant.
    pub const fn new(
        name: &'static str,
        label: &'static str,
        description: &'static str,
        setting_type: SettingType,
    ) -> Self {
        Self {
            name: SettingName::new(name),
            label,
            description,
            setting_type,
        }
    }

    pub fn is_secret(&self) -> bool {
        matches!(self.setting_type, SettingType::Text { secret: true, .. })
    }

    pub(crate) fn default(&self) -> Value {
        match self.setting_type {
            SettingType::Switch { default } => default.into(),
            SettingType::Text { default, .. } | SettingType::Choice { default, .. } => {
                default.into()
            }
        }
    }

    /// The value as it is stored, or what is wrong with it.
    pub(crate) fn accept(&self, value: &Value) -> Result<Value, String> {
        match (&self.setting_type, value) {
            (SettingType::Switch { .. }, Value::Bool(_)) => Ok(value.clone()),
            (SettingType::Switch { .. }, _) => Err("it has to be true or false".to_string()),
            (SettingType::Text { max_length, .. }, Value::String(text)) => {
                let text = text.trim();
                if text.chars().count() > *max_length {
                    return Err(format!("it can have at most {max_length} characters"));
                }
                if text.chars().any(char::is_control) {
                    return Err("it has to be a single line without control characters".to_string());
                }
                Ok(text.into())
            }
            (SettingType::Choice { choices, .. }, Value::String(text)) => {
                let known = choices.iter().any(|choice| choice.value == text);
                (known.then(|| value.clone())).ok_or("it has to be one of the choices".to_string())
            }
            _ => Err("it has to be a text".to_string()),
        }
    }
}

/// Turns the whole module on or off (MODULE-8).
#[derive(Debug, Serialize, JsonSchema)]
#[serde(transparent)]
pub struct EnabledSetting(Setting);

impl EnabledSetting {
    /// The same for all modules. It is an individual setting (SETTINGS-1).
    pub const NAME: SettingName = SettingName::new("enabled");

    pub const fn new(label: &'static str, description: &'static str, default: bool) -> Self {
        let setting_type = SettingType::Switch { default };
        Self(Setting::new("enabled", label, description, setting_type))
    }

    pub fn setting(&self) -> &Setting {
        &self.0
    }
}

/// The values as they are stored, or everything that is wrong with them. The messages never contain values.
pub fn accept(
    settings: &[&Setting],
    values: &Map<String, Value>,
) -> Result<SettingChanges, Vec<String>> {
    let mut changes = SettingChanges::new();
    let mut problems = Vec::new();
    for (name, value) in values {
        let Some(setting) = settings
            .iter()
            .find(|setting| setting.name.as_str() == name)
        else {
            problems.push("There is a value for an unknown setting.".to_string());
            continue;
        };
        match setting.accept(value) {
            Ok(value) => {
                let value = (value != setting.default()).then_some(value);
                changes.insert(setting.name.clone(), value);
            }
            Err(problem) => problems.push(format!("{}: {problem}.", setting.label)),
        }
    }
    if problems.is_empty() {
        Ok(changes)
    } else {
        Err(problems)
    }
}
