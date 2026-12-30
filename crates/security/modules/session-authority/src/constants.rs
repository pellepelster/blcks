//! All constants of this crate (CODE-1).

use std::time::Duration;

use blcks_module::ModuleType;
use jsonwebtoken::Algorithm;

// The module.

pub(crate) const TYPE: ModuleType = ModuleType::new("session-authority");

// Sessions.

pub const SESSION_DURATION: Duration = Duration::from_secs(8 * 60 * 60);
/// The name of the list of the sessions that ended (DATA-5).
pub(crate) const ENDED_SESSIONS: &str = "ended-sessions";
/// With Ed25519.
pub(crate) const ALGORITHM: Algorithm = Algorithm::EdDSA;

// Codes for apps.

/// Short, because everybody who sees a code can use it.
pub const APP_CODE_DURATION: Duration = Duration::from_secs(2 * 60);
/// The name of the list (DATA-5).
pub(crate) const APP_CODES: &str = "app-codes";
