//! All constants of this crate (CODE-1).

use blcks_module::ModuleType;

// The module.

pub(crate) const TYPE: ModuleType = ModuleType::new("users");
pub(crate) const ACCOUNTS: &str = "accounts";

/// So that the list needs no pages, and the replicated data stays small. Slightly more are possible if some
/// are added at the same time.
pub const MAX_USERS: usize = 1000;
/// In characters.
pub(crate) const MAX_NAME_LENGTH: usize = 64;

/// The name of the field in `StoredUser`.
pub(crate) const SESSIONS: &str = "sessions";

// Paths.

pub(crate) const SIGN_OUT_PATH: &str = "/accounts/{id}/sign-out";
pub(crate) const ACCOUNTS_PATH: &str = "/accounts";
pub(crate) const ACCOUNT_PATH: &str = "/accounts/{id}";
