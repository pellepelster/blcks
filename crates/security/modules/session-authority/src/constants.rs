//! All constants of this crate (CODE-1).

use std::time::Duration;

use blcks_module::ModuleType;
use jsonwebtoken::Algorithm;

// The module.

pub(crate) const TYPE: ModuleType = ModuleType::new("session-authority");

// Sessions.

pub const SESSION_DURATION: Duration = Duration::from_secs(8 * 60 * 60);
/// With Ed25519.
pub(crate) const ALGORITHM: Algorithm = Algorithm::EdDSA;
