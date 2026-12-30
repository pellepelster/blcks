//! All constants of this crate (CODE-1).

use blcks_module::ModuleType;

// The module.

/// `settings` is already a part of the paths of the API (MODULE-5).
pub(crate) const TYPE: ModuleType = ModuleType::new("module-settings");

// Follow the key of the module.

/// What administrators change for everybody.
pub(crate) const CONFIGURATION: &str = "configuration";
/// What each user has for themselves.
pub(crate) const USER_SETTINGS: &str = "settings";
