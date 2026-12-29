//! Where the replicated data of the modules is stored, and how often a change of it is tried.

use std::time::Duration;

use blcks_module::{ModuleId, ModuleType};

/// Everything that is replicated for modules. The API must not show these keys, because the values can be
/// secret.
pub const PREFIX: &str = "modules/";

/// How often a change is tried if others change the same value. Together, this is longer than a node
/// usually lags behind the leader.
pub const MAX_ATTEMPTS: usize = 10;
pub const RETRY_DELAY: Duration = Duration::from_millis(100);

/// Where all replicated data of a module is stored, like its directory (SETTINGS-1, DATA-5).
pub fn key_of(module_type: ModuleType, id: ModuleId) -> String {
    format!("{PREFIX}{module_type}/{id}")
}
