//! All constants of this crate (CODE-1).

use std::time::Duration;

use blcks_module::ModuleType;

pub(crate) const TYPE: ModuleType = ModuleType::new("node-data");

/// Not done for each check of the health, because it takes some time if there are many files.
pub(crate) const COUNT_INTERVAL: Duration = Duration::from_secs(30);
