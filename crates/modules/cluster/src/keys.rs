//! Where the replicated data of the modules is stored.

use blcks_module::{ModuleId, ModuleType};

/// Everything that is replicated for modules. The API must not show these keys, because the values can be
/// secret.
pub const PREFIX: &str = "modules/";

/// Where all replicated data of a module is stored, like its directory (SETTINGS-1, DATA-5).
pub fn key_of(module_type: ModuleType, id: ModuleId) -> String {
    format!("{PREFIX}{module_type}/{id}")
}
