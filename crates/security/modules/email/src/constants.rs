//! All constants of this crate (CODE-1).

use std::time::Duration;

use blcks_module::ModuleType;
use blcks_settings::SettingName;

// The module.

pub(crate) const TYPE: ModuleType = ModuleType::new("email");

/// How long to wait until the other nodes are told again that a session was ended.
pub(crate) const RETRY_INTERVAL: Duration =
    Duration::from_millis(if cfg!(test) { 20 } else { 10_000 });

pub(crate) const SUBJECT: &str = "Your code for solidblocks";

pub(crate) const ADDRESS: &str = "address";
pub(crate) const CODE: &str = "code";

// Codes.

pub(crate) const CODE_DURATION: Duration = Duration::from_secs(15 * 60);
/// With this, a code can not be found by trying.
pub(crate) const MAX_TRIES: u8 = 5;

/// The limits of the codes within the window. The last one is for all addresses together, so that the
/// mail server does not get too much to do.
pub(crate) const WINDOW: Duration = Duration::from_secs(60 * 60);
pub(crate) const MAX_CODES_PER_ADDRESS: usize = 5;
pub(crate) const MAX_CODES: usize = 60;
/// The same for a single client. They are lower, so that one alone can not use up the codes of others.
pub(crate) const MAX_CODES_PER_ADDRESS_AND_CLIENT: usize = 3;
pub(crate) const MAX_CODES_PER_CLIENT: usize = 30;

/// Without characters that look like others.
pub(crate) const ALPHABET: &[u8; 32] = b"0123456789ABCDEFGHJKMNPQRSTVWXYZ";
/// 40 random bits.
pub(crate) const CODE_LENGTH: usize = 8;

// Settings.

/// The module for the mail server has them now. One of them is a secret that nothing uses any more.
pub(crate) const MOVED: [SettingName; 6] = [
    SettingName::new("host"),
    SettingName::new("port"),
    SettingName::new("encryption"),
    SettingName::new("username"),
    SettingName::new("password"),
    SettingName::new("from"),
];
