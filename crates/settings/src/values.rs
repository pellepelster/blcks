//! The values of the settings of a module.

use std::fmt;

use serde_json::{Map, Value};

use crate::{BoxError, ModuleSettings, Setting};

/// The values of all settings of a module.
#[derive(Clone)]
pub struct SettingValues {
    description: &'static ModuleSettings,
    /// Only what is different from the default. Can have values that only another version knows.
    stored: Map<String, Value>,
}

/// Without the values, because some are secret.
impl fmt::Debug for SettingValues {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("SettingValues").finish_non_exhaustive()
    }
}

impl SettingValues {
    /// Uses the result of `to_stored`, or the default of all settings.
    pub fn from_stored(
        description: &'static ModuleSettings,
        stored: Option<&str>,
    ) -> Result<Self, BoxError> {
        let stored = match stored {
            // The error would contain a part of the values.
            Some(stored) => {
                serde_json::from_str(stored).map_err(|_| "the stored settings are damaged")?
            }
            None => Map::new(),
        };
        Ok(Self {
            description,
            stored,
        })
    }

    pub fn to_stored(&self) -> String {
        Value::Object(self.stored.clone()).to_string()
    }

    /// Replaces some of the values, or tells everything that is wrong with the new ones. The messages
    /// never contain values.
    pub fn changed(&self, changes: &Map<String, Value>) -> Result<Self, Vec<String>> {
        let mut changed = self.clone();
        let mut problems = Vec::new();
        for (name, value) in changes {
            let mut settings = self.description.settings.iter();
            let Some(setting) = settings.find(|setting| setting.name == name) else {
                problems.push("There is a value for an unknown setting.".to_string());
                continue;
            };
            match setting.accept(value) {
                Ok(value) if value == setting.default() => {
                    changed.stored.remove(name);
                }
                Ok(value) => {
                    changed.stored.insert(name.clone(), value);
                }
                Err(problem) => problems.push(format!("{}: {problem}.", setting.label)),
            }
        }
        if problems.is_empty() {
            Ok(changed)
        } else {
            Err(problems)
        }
    }

    /// Whether the module can use its settings.
    pub fn is_on(&self) -> bool {
        self.description
            .switch
            .is_none_or(|switch| self.switch(switch))
    }

    /// Panics if the setting is not a switch.
    pub fn switch(&self, setting: &Setting) -> bool {
        self.get(setting).as_bool().expect("it is a switch")
    }

    /// Panics if the setting is neither a text nor a choice.
    pub fn text(&self, setting: &Setting) -> String {
        match self.get(setting) {
            Value::String(text) => text,
            _ => panic!("the setting {} is not a text", setting.name),
        }
    }

    /// All values that can be shown, by the names of their settings.
    pub fn public(&self) -> Map<String, Value> {
        self.named(false, |setting| self.get(setting))
    }

    /// Whether the secret settings have a value, by their names.
    pub fn secrets(&self) -> Map<String, Value> {
        self.named(true, |setting| (self.get(setting) != "").into())
    }

    fn named(&self, secret: bool, value: impl Fn(&Setting) -> Value) -> Map<String, Value> {
        let settings = self.description.settings.iter();
        let settings = settings.filter(|setting| setting.is_secret() == secret);
        settings
            .map(|setting| (setting.name.to_string(), value(setting)))
            .collect()
    }

    /// The default if the stored value is not valid, e.g. because another version stored it.
    fn get(&self, setting: &Setting) -> Value {
        let stored = self.stored.get(setting.name);
        stored
            .and_then(|value| setting.accept(value).ok())
            .unwrap_or_else(|| setting.default())
    }
}
