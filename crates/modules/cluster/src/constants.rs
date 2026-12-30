//! All constants of this crate (CODE-1).

use blcks_module::ModuleType;

// The module.

pub(crate) const TYPE: ModuleType = ModuleType::new("cluster");

// Paths.

pub(crate) const KEY_PATH: &str = "/kv/{key}";

// Keys of the replicated data.

/// Everything that is replicated for modules. The API must not show these keys, because the values can be
/// secret.
pub const PREFIX: &str = "modules/";

/// Where older versions stored all settings of a module. Can still have secrets.
pub const OLD_SETTINGS_PREFIX: &str = "settings/";

// The database.

/// The name of the database.
pub(crate) const DATABASE: &str = "blcks";

// Data about users.

/// How long expired data is still stored, in seconds. So that a node whose clock is behind does not take it
/// for data that never existed.
pub(crate) const KEEP_DURATION: u64 = 60 * 60;
