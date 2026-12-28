//! The values of the settings of a module.

use std::collections::BTreeMap;
use std::fmt;

use serde_json::{Map, Value};

use crate::{EnabledSetting, Setting, SettingName};

/// New values, `None` for the default.
pub type SettingChanges = BTreeMap<SettingName, Option<Value>>;

/// The values of all settings of a module, only the ones that are different from the default.
#[derive(Clone, Default)]
pub struct Settings(BTreeMap<SettingName, Value>);

/// Without the values, because some are secret.
impl fmt::Debug for Settings {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("Settings").finish_non_exhaustive()
    }
}

impl Settings {
    pub fn new(stored: BTreeMap<SettingName, Value>) -> Self {
        Self(stored)
    }

    /// Replaces some of the values.
    pub fn with(&self, changes: &SettingChanges) -> Self {
        let mut changed = self.clone();
        for (name, value) in changes {
            match value {
                Some(value) => changed.0.insert(name.clone(), value.clone()),
                None => changed.0.remove(name),
            };
        }
        changed
    }

    /// Whether the module is turned on (MODULE-8).
    pub fn is_on(&self, enabled: &EnabledSetting) -> bool {
        self.switch(enabled.setting())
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

    /// The values of the settings that can be shown, by their names.
    pub fn public(&self, settings: &[&Setting]) -> Map<String, Value> {
        let shown = settings.iter().filter(|setting| !setting.is_secret());
        shown
            .map(|setting| (setting.name.to_string(), self.get(setting)))
            .collect()
    }

    /// Whether the secret settings have a value, by their names.
    pub fn secrets(&self, settings: &[&Setting]) -> Map<String, Value> {
        let secret = settings.iter().filter(|setting| setting.is_secret());
        secret
            .map(|setting| (setting.name.to_string(), (self.get(setting) != "").into()))
            .collect()
    }

    /// The default if the stored value is not valid, e.g. because another version stored it.
    fn get(&self, setting: &Setting) -> Value {
        let stored = self.0.get(&setting.name);
        stored
            .and_then(|value| setting.accept(value).ok())
            .unwrap_or_else(|| setting.default())
    }
}
