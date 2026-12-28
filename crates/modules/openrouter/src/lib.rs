//! Reads images and recordings with models of OpenRouter. Files are only sent when another part of the
//! node asks for it, and neither they nor the answers are stored or logged.

mod client;
mod ingredients;
#[cfg(test)]
mod tests;

use std::sync::Mutex;
use std::time::Duration;

use async_trait::async_trait;
use blcks_module::{BoxError, Health, HealthStatus, Module, ModuleType};
use blcks_module::{EnabledSetting, ModuleSettings, SettingsSource};
use blcks_settings::{Setting, SettingType, Settings};
use schemars::{JsonSchema, Schema, SchemaGenerator};
use serde::Serialize;

pub use self::client::OpenRouterError;
use self::client::{Client, Question};
pub use self::ingredients::Ingredient;

static ENABLED: EnabledSetting = EnabledSetting::new(
    "Use OpenRouter",
    "While this is off, nothing is sent to OpenRouter.",
    false,
);
static API_KEY: Setting = Setting::new(
    "api-key",
    "API key",
    "From openrouter.ai. It is checked there before it is saved, if OpenRouter is used.",
    SettingType::Text {
        default: "",
        max_length: 512,
        secret: true,
    },
);
static VISION_MODEL: Setting = Setting::new(
    "vision-model",
    "Model for images",
    "The ID of a model at OpenRouter that can read images.",
    model("anthropic/claude-haiku-5.5"),
);
static SPEECH_MODEL: Setting = Setting::new(
    "speech-model",
    "Model for recordings",
    "The ID of a model at OpenRouter that turns speech into text.",
    model("openai/whisper-large-v3-turbo"),
);
static SETTINGS: ModuleSettings = ModuleSettings {
    description: "Configure OpenRouter access to enable AI functions.",
    settings: &[&API_KEY, &VISION_MODEL, &SPEECH_MODEL],
};

const fn model(default: &'static str) -> SettingType {
    SettingType::Text {
        default,
        max_length: 200,
        secret: false,
    }
}

const TEXT_TIMEOUT: Duration = Duration::from_secs(60);
const INGREDIENTS_TIMEOUT: Duration = Duration::from_secs(90);
const TRANSCRIPTION_TIMEOUT: Duration = Duration::from_secs(90);

/// Models do not answer with nothing.
const NO_TEXT: &str = "<no text>";
const TEXT_PROMPT: &str = "Transcribe all text in this image exactly as written, in its reading order, \
                           keeping its line breaks. Answer with the transcribed text only, without any \
                           comment, description or formatting. If the image contains no text, answer \
                           with <no text>";

pub struct OpenRouterModule {
    settings: Box<dyn SettingsSource>,
    client: Client,
    problem: Mutex<Option<Problem>>,
}

/// Why the last request failed.
struct Problem {
    /// The problem does not matter anymore with another one.
    key: String,
    error: OpenRouterError,
}

#[derive(Serialize, JsonSchema)]
struct OpenRouterDetails {
    /// Why the last request failed, null if there is no problem.
    error: Option<String>,
}

impl OpenRouterModule {
    pub const TYPE: ModuleType = ModuleType::new("openrouter");
    pub const ENABLED: &'static EnabledSetting = &ENABLED;

    /// The settings have to be the ones of this module.
    pub fn new(settings: impl SettingsSource) -> Result<Self, BoxError> {
        Ok(Self::with_client(settings, Client::new()?))
    }

    fn with_client(settings: impl SettingsSource, client: Client) -> Self {
        Self {
            settings: Box::new(settings),
            client,
            problem: Mutex::default(),
        }
    }

    /// The text in an image, empty if there is none.
    pub async fn text(&self, image: &[u8], content_type: &str) -> Result<String, OpenRouterError> {
        let values = self.values().await?;
        let question = Question {
            model: &values.text(&VISION_MODEL),
            prompt: TEXT_PROMPT,
            image,
            content_type,
            schema: None,
            timeout: TEXT_TIMEOUT,
        };
        let key = values.text(&API_KEY);
        let answer = self.remember(&key, self.client.ask(&key, question).await)?;
        let answer = answer.trim();
        Ok(if answer == NO_TEXT { "" } else { answer }.to_string())
    }

    /// The ingredients of the recipe or the items of the shopping list in an image, empty if there are
    /// none.
    pub async fn ingredients(
        &self,
        image: &[u8],
        content_type: &str,
    ) -> Result<Vec<Ingredient>, OpenRouterError> {
        let values = self.values().await?;
        let question = Question {
            model: &values.text(&VISION_MODEL),
            prompt: ingredients::PROMPT,
            image,
            content_type,
            schema: Some(ingredients::schema()),
            timeout: INGREDIENTS_TIMEOUT,
        };
        let key = values.text(&API_KEY);
        ingredients::parse(&self.remember(&key, self.client.ask(&key, question).await)?)
    }

    /// What is said in a recording, empty if nothing is.
    pub async fn transcription(
        &self,
        recording: &[u8],
        content_type: &str,
    ) -> Result<String, OpenRouterError> {
        if content_type != "audio/wav" {
            return Err(OpenRouterError::UnsupportedType);
        }
        let values = self.values().await?;
        let (key, model) = (values.text(&API_KEY), values.text(&SPEECH_MODEL));
        let answer = (self.client)
            .transcribe(&key, &model, recording, "wav", TRANSCRIPTION_TIMEOUT)
            .await;
        Ok(self.remember(&key, answer)?.trim().to_string())
    }

    /// The current values, if OpenRouter can be used.
    async fn values(&self) -> Result<Settings, OpenRouterError> {
        let values = self.settings.settings().await;
        let values = values.map_err(|_| OpenRouterError::NoSettings)?;
        values.ok_or(OpenRouterError::Off)
    }

    /// For the health. Other errors can have a reason that has nothing to do with the module, e.g. the
    /// file.
    fn remember<T>(
        &self,
        key: &str,
        result: Result<T, OpenRouterError>,
    ) -> Result<T, OpenRouterError> {
        use OpenRouterError::{KeyRefused, NotReachable};
        let mut problem = self.problem.lock().unwrap();
        match &result {
            Ok(_) => *problem = None,
            Err(error @ (KeyRefused | NotReachable)) => {
                *problem = Some(Problem {
                    key: key.to_string(),
                    error: error.clone(),
                });
            }
            Err(_) => {}
        }
        result
    }
}

#[async_trait]
impl Module for OpenRouterModule {
    fn module_type(&self) -> ModuleType {
        Self::TYPE
    }

    fn name(&self) -> &'static str {
        "OpenRouter"
    }

    async fn health(&self) -> Health {
        let error = match self.values().await {
            Ok(values) => {
                let key = values.text(&API_KEY);
                if key.is_empty() {
                    // Possible if two administrators change the settings at the same time.
                    Some("there is no API key".to_string())
                } else {
                    let problem = self.problem.lock().unwrap();
                    let problem = problem.as_ref().filter(|problem| problem.key == key);
                    problem.map(|problem| problem.error.to_string())
                }
            }
            // It was turned off just now.
            Err(OpenRouterError::Off) => None,
            Err(error) => Some(error.to_string()),
        };
        let status = match error {
            Some(_) => HealthStatus::Degraded,
            None => HealthStatus::Healthy,
        };
        Health::new(status, OpenRouterDetails { error })
    }

    fn details_schema(&self, generator: &mut SchemaGenerator) -> Schema {
        generator.subschema_for::<OpenRouterDetails>()
    }

    fn settings(&self) -> Option<&'static ModuleSettings> {
        Some(&SETTINGS)
    }

    fn enabled_setting(&self) -> Option<&'static EnabledSetting> {
        Some(&ENABLED)
    }

    fn settings_source(&self) -> Option<&dyn SettingsSource> {
        Some(&*self.settings)
    }

    /// Asks OpenRouter whether it accepts a new key. Nothing is sent while it is turned off.
    async fn check_settings(&self, old: &Settings, new: &Settings) -> Vec<String> {
        if !ENABLED.is_on(new) {
            return Vec::new();
        }
        let key = new.text(&API_KEY);
        if key.is_empty() {
            return vec!["API key: it is needed to use OpenRouter.".to_string()];
        }
        if ENABLED.is_on(old) && old.text(&API_KEY) == key {
            return Vec::new();
        }
        match self.client.check_key(&key).await {
            Ok(()) => {
                *self.problem.lock().unwrap() = None;
                Vec::new()
            }
            Err(OpenRouterError::KeyRefused) => {
                vec!["API key: OpenRouter does not accept it.".to_string()]
            }
            Err(error) => vec![format!(
                "API key: it could not be checked, because {error}."
            )],
        }
    }
}
