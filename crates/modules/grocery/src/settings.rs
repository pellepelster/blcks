//! The off switch of the module (MODULE-8), and what each user can change (SETTINGS-2).

use blcks_module::{EnabledSetting, ModuleSettings};
use blcks_settings::{Setting, SettingType};

pub(crate) static ENABLED: EnabledSetting = EnabledSetting::new(
    "Use the grocery lists",
    "While this is off, nobody can read or change the lists. They are kept.",
    true,
);

pub(crate) static AI: Setting = Setting::new(
    "ai",
    "Find the items in my photos with AI",
    "When you ask for it, the photo is sent to an AI service on the internet. An administrator has to set it up.",
    SettingType::Switch { default: false },
);

pub(crate) static USER_SETTINGS: ModuleSettings = ModuleSettings {
    description: "Only for you, others do not see it.",
    settings: &[&AI],
};
