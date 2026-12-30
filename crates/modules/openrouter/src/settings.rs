//! The configuration of the module (MODULE-6).

use blcks_module::{EnabledSetting, ModuleSettings};
use blcks_settings::{Setting, SettingType};

pub(crate) static ENABLED: EnabledSetting = EnabledSetting::new(
    "Use OpenRouter",
    "While this is off, nothing is sent to OpenRouter.",
    false,
);

pub(crate) static API_KEY: Setting = Setting::new(
    "api-key",
    "API key",
    "From openrouter.ai. It is checked there before it is saved, if OpenRouter is used.",
    SettingType::Text {
        default: "",
        max_length: 512,
        secret: true,
    },
);

pub(crate) static VISION_MODEL: Setting = Setting::new(
    "vision-model",
    "Model for images",
    "The ID of a model at OpenRouter that can read images.",
    model("anthropic/claude-haiku-5.5"),
);

pub(crate) static SPEECH_MODEL: Setting = Setting::new(
    "speech-model",
    "Model for recordings",
    "The ID of a model at OpenRouter that turns speech into text.",
    model("openai/whisper-large-v3-turbo"),
);

pub(crate) static CONFIGURATION: ModuleSettings = ModuleSettings {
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
