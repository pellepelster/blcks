//! Where the replicated data of the modules is stored.

use blcks_base::check_id;

pub use crate::constants::PREFIX;
use crate::{ModuleId, ModuleType};

/// Whether the replicated value of this key belongs to a module.
pub fn is_of_a_module(key: &str) -> bool {
    key.starts_with(PREFIX)
}

/// Where all replicated data of a module is stored, like its directory (SETTINGS-1, DATA-5). Only has an ID if
/// the module has one (MODULE-2).
pub fn key_of(module_type: ModuleType, id: Option<ModuleId>) -> String {
    let id = id.map(|id| format!("/{id}")).unwrap_or_default();
    format!("{PREFIX}{module_type}{id}")
}

/// What the keys of all entries of one list of a module start with, and no others (DATA-5). Panics if the
/// name of the list is not valid (NAMING-1).
pub fn list_prefix(module_type: ModuleType, id: Option<ModuleId>, list: &'static str) -> String {
    check_id(list);
    format!("{}/{list}/", key_of(module_type, id))
}

#[cfg(test)]
mod tests {
    use std::panic::catch_unwind;

    use super::*;

    #[test]
    fn module_6_knows_the_keys_of_the_modules() {
        for key in ["modules/first/configuration", "modules/first/other/enabled"] {
            assert!(is_of_a_module(key), "{key}");
        }
        assert!(!is_of_a_module("module"));
    }

    #[test]
    fn data_5_a_list_is_below_the_key_of_its_module() {
        let first = ModuleType::new("first");
        let prefix = |list| list_prefix(first, None, list);
        assert_eq!(prefix("list"), "modules/first/list/");
        let other = Some(ModuleId::new("other"));
        assert_eq!(
            list_prefix(first, other, "list"),
            "modules/first/other/list/"
        );
        for list in ["", "a/b", "List"] {
            assert!(catch_unwind(|| prefix(list)).is_err(), "{list}");
        }
    }
}
