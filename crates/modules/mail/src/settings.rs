//! The admin settings of the module (MODULE-6).

use std::fmt;

use blcks_module::{EnabledSetting, ModuleSettings};
use blcks_settings::{Choice, Setting, SettingType, Settings};
use zeroize::Zeroizing;

use crate::smtp::{Encryption, Mailer, SmtpOptions};

pub(crate) static ENABLED: EnabledSetting = EnabledSetting::new(
    "Use the mail server",
    "While this is off, no emails are sent.",
    false,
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
    "The mail server gets it. If the mail server changes, it has to be entered again.",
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
    description: "Send emails with a mail server, e.g. the codes to log in.",
    settings: &[&HOST, &PORT, &ENCRYPTION, &USERNAME, &PASSWORD, &FROM],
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
#[derive(Debug)]
pub(crate) struct InvalidSetting(pub(crate) &'static Setting, pub(crate) &'static str);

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

impl fmt::Display for InvalidSetting {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "{}: {}.", self.0.label(), self.1)
    }
}

/// How to send emails, or the first problem.
pub(crate) fn mailer(settings: &Settings) -> Result<(SmtpOptions, Mailer), InvalidSetting> {
    let options = smtp_options(settings)?;
    let mailer = Mailer::new(&options)?;
    Ok((options, mailer))
}
