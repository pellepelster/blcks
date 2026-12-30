//! The configuration of the module (MODULE-6).

use std::collections::HashSet;

use blcks_authentication::parse_address;
use blcks_module::{EnabledSetting, ModuleSettings};
use blcks_problem::Text;
use blcks_settings::{Setting, SettingType, Settings};

use crate::texts;

pub(crate) static ENABLED: EnabledSetting = EnabledSetting::new(
    "Use the login by email",
    "While this is off, nobody can log in by email, and the sessions of this login are not accepted.",
    false,
);
pub(crate) static ADDRESSES: Setting = Setting::new(
    "addresses",
    "Administrators",
    "The email addresses of the administrators, with commas between them. All other users are on the page of the \
     users.",
    text(2000),
);
pub(crate) static CONFIGURATION: ModuleSettings = ModuleSettings {
    description: "Log in with a code that is sent by email.",
    settings: &[&ADDRESSES],
};

const fn text(max_length: usize) -> SettingType {
    SettingType::Text {
        default: "",
        max_length,
        secret: false,
    }
}

/// The addresses of the administrators, or what is wrong. The error never contains a value.
pub(crate) fn administrators(settings: &Settings) -> Result<HashSet<String>, &'static Text> {
    let addresses = settings.text(&ADDRESSES);
    let addresses = addresses.split(',').map(str::trim);
    let addresses = addresses.filter(|address| !address.is_empty());
    let addresses: Option<HashSet<_>> = addresses.map(parse_address).collect();
    let addresses = addresses.ok_or(&texts::INVALID_ADDRESSES)?;
    if addresses.is_empty() {
        return Err(&texts::NO_ADDRESSES);
    }
    Ok(addresses)
}
