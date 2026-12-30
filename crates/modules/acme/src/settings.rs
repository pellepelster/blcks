//! The configuration of the module (MODULE-6).

use blcks_module::{EnabledSetting, ModuleSettings};
use blcks_settings::{Setting, SettingType};

pub(crate) static ENABLED: EnabledSetting = EnabledSetting::new(
    "Use HTTPS",
    "While this is on, the cluster gets a certificate for the domain. Everybody who reaches a node can then open \
     the web apps and the API at the ports 80 and 443.",
    false,
);

pub(crate) static DOMAIN: Setting = Setting::new(
    "domain",
    "Domain",
    "For example blcks.example.org. It has to lead to the nodes of this cluster.",
    text(253),
);

pub(crate) static EMAIL: Setting = Setting::new(
    "email",
    "Email address",
    "Optional, for the account at Let's Encrypt.",
    text(254),
);

pub(crate) static TERMS: Setting = Setting::new(
    "accept-terms",
    "I accept the terms of Let's Encrypt",
    "They are at letsencrypt.org/repository.",
    SettingType::Switch { default: false },
);

pub(crate) static TEST_SERVER: Setting = Setting::new(
    "test-server",
    "Use the test server",
    "Browsers do not trust its certificates. It is for a first attempt, because Let's Encrypt limits how many \
     attempts can fail.",
    SettingType::Switch { default: false },
);

pub(crate) static CONFIGURATION: ModuleSettings = ModuleSettings {
    description: "Get a certificate from Let's Encrypt, and offer the web apps and the API with HTTPS.",
    settings: &[&DOMAIN, &EMAIL, &TERMS, &TEST_SERVER],
};

const fn text(max_length: usize) -> SettingType {
    SettingType::Text {
        default: "",
        max_length,
        secret: false,
    }
}
