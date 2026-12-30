//! What settings there are, and which values they can have.

use schemars::JsonSchema;
use serde::Serialize;
use serde_json::{Map, Value};

use crate::{SettingChanges, SettingName};

#[derive(Debug, Serialize, JsonSchema)]
pub struct Setting {
    /// Never changes, because the stored value is found by it.
    pub(crate) name: SettingName,
    pub(crate) label: &'static str,
    description: &'static str,
    #[serde(flatten)]
    pub(crate) setting_type: SettingType,
    /// Whether the config file of a node can have a value for it (SETTINGS-3).
    #[serde(skip)]
    allowed_in_file: bool,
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
            allowed_in_file: false,
        }
    }

    /// Lets the config file of a node have a value for it, which is not possible by default.
    #[must_use]
    pub const fn allow_in_file(mut self) -> Self {
        self.set_allowed_in_file();
        self
    }

    /// Like `allow_in_file`, for constants that contain a setting.
    pub const fn set_allowed_in_file(&mut self) {
        self.allowed_in_file = true;
    }

    pub fn is_allowed_in_file(&self) -> bool {
        self.allowed_in_file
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
    pub fn change(&self, value: &Value) -> Result<Option<Value>, String> {
        let value = self.accept(value)?;
        Ok((value != self.default()).then_some(value))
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

/// What is wrong with a value. Never contains the value.
pub enum Problem<'a> {
    UnknownSetting,
    Wrong {
        setting: &'a Setting,
        reason: String,
    },
}

/// The values as they are stored, and everything that is wrong. `check` can refuse more of them, with the
/// reason.
pub fn accept_with<'a>(
    settings: &[&'a Setting],
    values: &Map<String, Value>,
    check: impl Fn(&Setting) -> Result<(), String>,
) -> (SettingChanges, Vec<Problem<'a>>) {
    let mut changes = SettingChanges::new();
    let mut problems = Vec::new();
    for (name, value) in values {
        let setting = settings
            .iter()
            .find(|setting| setting.name.as_str() == name);
        let Some(&setting) = setting else {
            problems.push(Problem::UnknownSetting);
            continue;
        };
        match check(setting).and_then(|()| setting.change(value)) {
            Ok(value) => {
                changes.insert(setting.name.clone(), value);
            }
            Err(reason) => problems.push(Problem::Wrong { setting, reason }),
        }
    }
    (changes, problems)
}

/// The values as they are stored, or everything that is wrong with them. The messages never contain values.
pub fn accept(
    settings: &[&Setting],
    values: &Map<String, Value>,
) -> Result<SettingChanges, Vec<String>> {
    let (changes, problems) = accept_with(settings, values, |_| Ok(()));
    let text = |problem| match problem {
        Problem::UnknownSetting => "There is a value for an unknown setting.".to_string(),
        Problem::Wrong { setting, reason } => format!("{}: {reason}.", setting.label),
    };
    let problems: Vec<_> = problems.into_iter().map(text).collect();
    if problems.is_empty() {
        Ok(changes)
    } else {
        Err(problems)
    }
}
