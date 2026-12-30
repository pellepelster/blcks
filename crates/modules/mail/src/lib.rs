//! Sends emails for other modules with the mail server of the cluster. Neither the emails nor their addresses
//! are stored or logged.

mod settings;
mod smtp;
#[cfg(test)]
mod tests;

use std::sync::Mutex;

use async_trait::async_trait;
use blcks_module::{
    EnabledSetting, Health, HealthStatus, Module, ModuleSettings, ModuleType, SettingsSource,
};
use blcks_settings::{SettingChanges, Settings};
use schemars::{JsonSchema, Schema, SchemaGenerator};
use serde::Serialize;

use self::settings::{ENABLED, HOST, InvalidSetting, PASSWORD, SETTINGS, mailer};
use self::smtp::{Mailer, SmtpOptions};

/// Never contains the address or the content of an email.
#[derive(Clone, Debug, PartialEq, Eq, thiserror::Error)]
pub enum MailError {
    #[error("the mail server is turned off")]
    Off,
    #[error("the settings of the mail server can not be read")]
    NoSettings,
    /// Only possible if two administrators changed them at the same time.
    #[error("the settings of the mail server are not valid")]
    InvalidSettings,
    #[error("{0}")]
    NotSent(String),
}

/// What other modules need to send emails.
#[async_trait]
pub trait MailSender: Send + Sync + 'static {
    /// Why no emails can be sent now. Sends nothing.
    async fn check_ready(&self) -> Result<(), MailError>;

    /// Waits until the mail server has accepted the email.
    async fn send(&self, address: &str, subject: &str, text: &str) -> Result<(), MailError>;
}

pub struct MailModule {
    settings: Box<dyn SettingsSource>,
    problem: Mutex<Option<Problem>>,
}

/// Why the last email could not be sent.
struct Problem {
    /// The problem does not matter anymore with other ones.
    options: SmtpOptions,
    error: String,
}

#[derive(Serialize, JsonSchema)]
struct MailDetails {
    /// Why the last email could not be sent, or what is wrong with the settings. Null if there is no problem,
    /// or if no email was sent yet.
    error: Option<String>,
}

impl MailModule {
    pub const TYPE: ModuleType = ModuleType::new("mail");
    pub const ENABLED: &'static EnabledSetting = &ENABLED;

    /// The settings have to be the ones of this module.
    pub fn new(settings: impl SettingsSource) -> Self {
        Self {
            settings: Box::new(settings),
            problem: Mutex::default(),
        }
    }

    /// The current values, if the mail server is on.
    async fn values(&self) -> Result<Settings, MailError> {
        let settings = self.settings.settings().await;
        let settings = settings.map_err(|_| MailError::NoSettings)?;
        settings.ok_or(MailError::Off)
    }

    async fn mailer(&self) -> Result<(SmtpOptions, Mailer), MailError> {
        mailer(&self.values().await?).map_err(|InvalidSetting(..)| MailError::InvalidSettings)
    }

    async fn error(&self) -> Option<String> {
        let settings = match self.values().await {
            Ok(settings) => settings,
            // It was turned off just now.
            Err(MailError::Off) => return None,
            Err(error) => return Some(error.to_string()),
        };
        let options = match mailer(&settings) {
            Ok((options, _)) => options,
            Err(problem) => return Some(problem.to_string()),
        };
        let problem = self.problem.lock().unwrap();
        let problem = problem.as_ref();
        let problem = problem.filter(|problem| problem.options == options);
        problem.map(|problem| problem.error.clone())
    }
}

#[async_trait]
impl MailSender for MailModule {
    async fn check_ready(&self) -> Result<(), MailError> {
        self.mailer().await.map(drop)
    }

    async fn send(&self, address: &str, subject: &str, text: &str) -> Result<(), MailError> {
        let (options, mailer) = self.mailer().await?;
        let sent = mailer.send(address, subject, text).await;
        let error = sent.clone().err();
        *self.problem.lock().unwrap() = error.map(|error| Problem { options, error });
        sent.map_err(MailError::NotSent)
    }
}

#[async_trait]
impl Module for MailModule {
    fn module_type(&self) -> ModuleType {
        Self::TYPE
    }

    fn name(&self) -> &'static str {
        "mail server"
    }

    async fn health(&self) -> Health {
        let error = self.error().await;
        let status = match error {
            Some(_) => HealthStatus::Degraded,
            None => HealthStatus::Healthy,
        };
        Health::new(status, MailDetails { error })
    }

    fn details_schema(&self, generator: &mut SchemaGenerator) -> Schema {
        generator.subschema_for::<MailDetails>()
    }

    fn admin_settings(&self) -> Option<&'static ModuleSettings> {
        Some(&SETTINGS)
    }

    fn enabled_setting(&self) -> Option<&'static EnabledSetting> {
        Some(&ENABLED)
    }

    fn settings_source(&self) -> Option<&dyn SettingsSource> {
        Some(&*self.settings)
    }

    /// The password is only for the server it was entered for, so another one never gets it.
    fn complete_changes(&self, old: &Settings, changes: &mut SettingChanges) {
        let new = old.with(changes);
        if new.text(&HOST) != old.text(&HOST) {
            changes.entry(PASSWORD.name().clone()).or_insert(None);
        }
    }

    /// Does not connect to the mail server, because the next email tells if it works.
    async fn check_settings(&self, _old: &Settings, new: &Settings) -> Vec<String> {
        if !ENABLED.is_on(new) {
            return Vec::new();
        }
        let problem = mailer(new).err();
        problem.iter().map(InvalidSetting::to_string).collect()
    }
}
