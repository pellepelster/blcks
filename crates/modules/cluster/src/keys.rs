//! Where the replicated data of the modules is stored.

use blcks_module::{ModuleId, ModuleType};

pub use crate::constants::{OLD_SETTINGS_PREFIX, PREFIX};

/// Whether the replicated value of this key belongs to a module.
pub fn is_of_a_module(key: &str) -> bool {
    key.starts_with(PREFIX) || key.starts_with(OLD_SETTINGS_PREFIX)
}

/// Where all replicated data of a module is stored, like its directory (SETTINGS-1, DATA-5).
pub fn key_of(module_type: ModuleType, id: ModuleId) -> String {
    format!("{PREFIX}{module_type}/{id}")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn module_6_knows_the_keys_of_the_modules() {
        for key in [
            "modules/first/default",
            "modules/first/other/enabled",
            "settings/first",
        ] {
            assert!(is_of_a_module(key), "{key}");
        }
        assert!(!is_of_a_module("module"));
    }
}
