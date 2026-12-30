//! The admin settings of the module (MODULE-6).

use blcks_module::{EnabledSetting, ModuleSettings};
use blcks_problem::Problem;
use blcks_settings::{Choice, Setting, SettingType, Settings};
use zeroize::Zeroizing;

use crate::smtp::{Encryption, Mailer, SmtpOptions};
use crate::texts;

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

/// Without a port that is not valid.
fn smtp_options(settings: &Settings) -> (SmtpOptions, Option<Problem>) {
    let optional = |setting| Some(settings.text(setting)).filter(|text| !text.is_empty());
    let port = optional(&PORT).map(|port| port.parse().ok().filter(|port| *port != 0));
    let problem = (port == Some(None)).then(|| Problem::from(&texts::INVALID_PORT));
    let options = SmtpOptions {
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
    };
    (options, problem)
}

/// How to send emails, or everything that is wrong (API-5).
pub(crate) fn mailer(settings: &Settings) -> Result<(SmtpOptions, Mailer), Vec<Problem>> {
    let (options, problem) = smtp_options(settings);
    match (Mailer::new(&options), problem) {
        (Ok(mailer), None) => Ok((options, mailer)),
        (mailer, problem) => {
            let others = mailer.err().unwrap_or_default();
            Err(problem.into_iter().chain(others).collect())
        }
    }
}
