//! All constants of this crate (CODE-1).

use std::time::Duration;

use blcks_module::ModuleGroup;

// Failed logins.

/// How many logins of a client can fail within the window, for each way to log in. Counted for each client, so
/// that nobody can lock out the others.
pub(crate) const MAX_FAILURES: usize = 10;
pub(crate) const WINDOW: Duration = Duration::from_secs(60);
/// So that the memory is limited. More clients are not counted: the limit only slows down attempts, and nobody
/// can guess what is needed to log in anyway.
pub(crate) const MAX_CLIENTS: usize = 10_000;

// Login modules.

/// The group of all authentication modules (MODULE-5).
pub const LOGIN: ModuleGroup = ModuleGroup::new("login");

/// The name that an answer has the state of its step by. No field can have it.
pub const STATE: &str = "state";
