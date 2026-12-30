//! All constants of this crate (CODE-1).

use blcks_module::ModuleType;

// The module.

/// `settings` is already a part of the paths of the API (MODULE-5).
pub(crate) const TYPE: ModuleType = ModuleType::new("module-settings");

// Settings of the users.

/// Follows the key of the module.
pub(crate) const USER_SETTINGS: &str = "user-settings";
