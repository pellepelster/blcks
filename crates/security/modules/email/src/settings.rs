//! The admin settings of the module (MODULE-6).

use std::collections::HashSet;

use blcks_authentication::parse_address;
use blcks_module::{EnabledSetting, ModuleSettings};
use blcks_settings::{Choice, Setting, SettingType, Settings};
use zeroize::Zeroizing;

use crate::mail::{Encryption, Mailer, SmtpOptions};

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
pub(crate) static HOST: Setting = Setting::new(
    "host",
    "Mail server",
    "For example mail.example.org.",
    text(253),
);
pub(crate) static PORT: Setting = Setting::new(
    "port",
    "Port",
    "Optional. The default is 587 for STARTTLS, 465 for TLS, and 25 without encryption.",
    text(5),
);
pub(crate) static ENCRYPTION: Setting = Setting::new(
    "encryption",
    "Encryption",
    "Only a mail server on the same machine as the node can be used without encryption.",
    SettingType::Choice {
        default: STARTTLS,
        choices: &[
            Choice {
                value: STARTTLS,
                label: "STARTTLS",
            },
            Choice {
                value: TLS,
                label: "TLS",
            },
            Choice {
                value: NONE,
                label: "None",
            },
        ],
    },
);
pub(crate) static USERNAME: Setting = Setting::new(
    "username",
    "User name",
    "Optional, only with a password.",
    text(254),
);
pub(crate) static PASSWORD: Setting = Setting::new(
    "password",
    "Password",
    "The mail server gets it, so check the name of the server first.",
    SettingType::Text {
        default: "",
        max_length: 1000,
        secret: true,
    },
);
pub(crate) static FROM: Setting = Setting::new(
    "from",
    "Sender",
    "The address that the emails come from, for example blcks@example.org.",
    text(254),
);
pub(crate) static SETTINGS: ModuleSettings = ModuleSettings {
    description: "Log in with a code that is sent by email.",
    settings: &[
        &ADDRESSES,
        &HOST,
        &PORT,
        &ENCRYPTION,
        &USERNAME,
        &PASSWORD,
        &FROM,
    ],
};

const STARTTLS: &str = "starttls";
const TLS: &str = "tls";
const NONE: &str = "none";

const fn text(max_length: usize) -> SettingType {
    SettingType::Text {
        default: "",
        max_length,
        secret: false,
    }
}

/// A setting, and what is wrong with it. Never contains the value.
pub(crate) struct InvalidSetting(pub(crate) &'static Setting, pub(crate) &'static str);

/// The addresses of the administrators.
pub(crate) fn administrators(settings: &Settings) -> Result<HashSet<String>, InvalidSetting> {
    let addresses = settings.text(&ADDRESSES);
    let addresses = addresses.split(',').map(str::trim);
    let addresses = addresses.filter(|address| !address.is_empty());
    let addresses: Option<HashSet<_>> = addresses.map(parse_address).collect();
    let problem = "it has to be email addresses with commas between them";
    let addresses = addresses.ok_or(InvalidSetting(&ADDRESSES, problem))?;
    if addresses.is_empty() {
        return Err(InvalidSetting(&ADDRESSES, "at least one is needed"));
    }
    Ok(addresses)
}

pub(crate) fn smtp_options(settings: &Settings) -> Result<SmtpOptions, InvalidSetting> {
    let optional = |setting| Some(settings.text(setting)).filter(|text| !text.is_empty());
    let port = optional(&PORT).map(|port| port.parse().ok().filter(|port| *port != 0));
    if port == Some(None) {
        return Err(InvalidSetting(&PORT, "it has to be a number up to 65535"));
    }
    Ok(SmtpOptions {
        host: settings.text(&HOST),
        port: port.flatten(),
        encryption: match &*settings.text(&ENCRYPTION) {
            TLS => Encryption::Tls,
            NONE => Encryption::None,
            _ => Encryption::StartTls,
        },
        username: optional(&USERNAME),
        password: optional(&PASSWORD).map(Zeroizing::new),
        from: settings.text(&FROM),
    })
}

/// Everything that is wrong, in the order of the settings, but only the first problem with the mail server.
pub(crate) fn problems_of(settings: &Settings) -> Vec<String> {
    let mailer = smtp_options(settings).and_then(|options| Mailer::new(&options));
    [administrators(settings).err(), mailer.err()]
        .into_iter()
        .flatten()
        .map(|InvalidSetting(setting, problem)| format!("{}: {problem}.", setting.label()))
        .collect()
}
