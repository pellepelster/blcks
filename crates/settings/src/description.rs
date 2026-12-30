//! What settings there are, and which values they can have.

use blcks_problem::Problem;
use serde_json::{Map, Value};

use crate::{SettingChanges, SettingName, texts};

#[derive(Debug)]
pub struct Setting {
    /// Never changes, because the stored value is found by it.
    pub(crate) name: SettingName,
    pub(crate) label: &'static str,
    description: &'static str,
    pub(crate) setting_type: SettingType,
}

#[derive(Debug)]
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

impl SettingType {
    /// A text that is empty by default, and can be read.
    pub const fn text(max_length: usize) -> Self {
        Self::Text {
            default: "",
            max_length,
            secret: false,
        }
    }
}

#[derive(Debug)]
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

    pub fn name(&self) -> &SettingName {
        &self.name
    }

    pub fn label(&self) -> &'static str {
        self.label
    }

    pub fn description(&self) -> &'static str {
        self.description
    }

    pub fn setting_type(&self) -> &SettingType {
        &self.setting_type
    }

    /// Fails if the description contradicts itself.
    pub fn check(&self) -> Result<(), String> {
        let (name, default) = (&self.name, self.default());
        if self.accept(&default).ok().as_ref() != Some(&default) {
            return Err(format!("the default of the setting {name} is not valid"));
        }
        if self.is_secret() && default != "" {
            return Err(format!(
                "the default of the secret setting {name} is not empty"
            ));
        }
        Ok(())
    }

    pub(crate) fn default(&self) -> Value {
        match self.setting_type {
            SettingType::Switch { default } => default.into(),
            SettingType::Text { default, .. } | SettingType::Choice { default, .. } => {
                default.into()
            }
        }
    }

    /// The new value as a change, or what is wrong with it. The message never contains the value.
    pub fn change(&self, value: &Value) -> Result<Option<Value>, Problem> {
        let value = self.accept(value)?;
        Ok((value != self.default()).then_some(value))
    }

    /// The value as it is stored, or what is wrong with it.
    pub(crate) fn accept(&self, value: &Value) -> Result<Value, Problem> {
        let problem = |text| {
            Problem::from(text)
                .with(self.label)
                .of_field(self.name.to_string())
        };
        match (&self.setting_type, value) {
            (SettingType::Switch { .. }, Value::Bool(_)) => Ok(value.clone()),
            (SettingType::Switch { .. }, _) => Err(problem(&texts::NOT_A_SWITCH)),
            (SettingType::Text { max_length, .. }, Value::String(text)) => {
                let text = text.trim();
                if text.chars().count() > *max_length {
                    return Err(problem(&texts::TOO_LONG).with(max_length));
                }
                if text.chars().any(char::is_control) {
                    return Err(problem(&texts::NOT_A_LINE));
                }
                Ok(text.into())
            }
            (SettingType::Choice { choices, .. }, Value::String(text)) => {
                let known = choices.iter().any(|choice| choice.value == text);
                (known.then(|| value.clone())).ok_or_else(|| problem(&texts::NOT_A_CHOICE))
            }
            _ => Err(problem(&texts::NOT_A_TEXT)),
        }
    }
}

/// The valid values as they are stored, and everything that is wrong with the others (API-5). If there is a problem,
/// nothing may be changed (API-6).
pub fn accept(
    settings: &[&Setting],
    values: &Map<String, Value>,
) -> (SettingChanges, Vec<Problem>) {
    let mut changes = SettingChanges::new();
    let mut problems = Vec::new();
    for (name, value) in values {
        let setting = settings
            .iter()
            .find(|setting| setting.name.as_str() == name);
        let Some(setting) = setting else {
            problems.push(Problem::from(&texts::UNKNOWN_SETTING).of_field(name.clone()));
            continue;
        };
        match setting.change(value) {
            Ok(value) => {
                changes.insert(setting.name.clone(), value);
            }
            Err(problem) => problems.push(problem),
        }
    }
    (changes, problems)
}
