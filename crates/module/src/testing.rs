//! Where the modules get their settings from in tests, without a cluster.

use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};

use async_trait::async_trait;
use blcks_settings::{Settings, accept};
use serde_json::Value;

use crate::{BoxError, ConfigurationSource, EnabledSetting, ModuleSettings, UserSettingsSource};

/// The configuration of one module, which can be changed.
#[derive(Clone)]
pub struct TestConfiguration {
    enabled: &'static EnabledSetting,
    described: &'static ModuleSettings,
    values: Arc<Mutex<Settings>>,
}

impl TestConfiguration {
    pub fn new(
        enabled: &'static EnabledSetting,
        described: &'static ModuleSettings,
        values: &Value,
    ) -> Self {
        let values = values_of(enabled, described, values);
        Self {
            enabled,
            described,
            values: Arc::new(Mutex::new(values)),
        }
    }

    /// Replaces all values.
    pub fn set(&self, values: &Value) {
        *self.values.lock().unwrap() = values_of(self.enabled, self.described, values);
    }
}

#[async_trait]
impl ConfigurationSource for TestConfiguration {
    async fn settings(&self) -> Result<Option<Settings>, BoxError> {
        let values = self.values.lock().unwrap().clone();
        Ok(self.enabled.is_on(&values).then_some(values))
    }
}

/// The values of a JSON object. All others have their defaults.
pub fn values_of(
    enabled: &'static EnabledSetting,
    described: &'static ModuleSettings,
    values: &Value,
) -> Settings {
    let mut settings = vec![enabled.setting()];
    settings.extend(described.settings);
    let changes = accept(&settings, values.as_object().unwrap()).0;
    Settings::default().with(&changes)
}

/// The module is always on, and everything has its default, also for all users.
pub struct DefaultSettings;

#[async_trait]
impl ConfigurationSource for DefaultSettings {
    async fn settings(&self) -> Result<Option<Settings>, BoxError> {
        Ok(Some(Settings::default()))
    }
}

#[async_trait]
impl UserSettingsSource for DefaultSettings {
    async fn user_settings(&self, _: &str) -> Result<Settings, BoxError> {
        Ok(Settings::default())
    }
}

/// Tells whether the module is on. Everything else has its default.
pub struct Switch(pub Arc<AtomicBool>);

#[async_trait]
impl ConfigurationSource for Switch {
    async fn settings(&self) -> Result<Option<Settings>, BoxError> {
        let is_on = self.0.load(Ordering::SeqCst);
        Ok(is_on.then(Settings::default))
    }
}
