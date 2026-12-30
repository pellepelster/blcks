//! The health of a node, as it is sent to others (CODE-2).

use std::collections::BTreeMap;

use blcks_module::{Health, HealthStatus};
use serde::{Deserialize, Serialize};

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct HealthReport {
    /// The worst one of all modules.
    pub status: HealthStatus,
    /// By the key of the module, see [`module_key`].
    pub modules: BTreeMap<String, ModuleHealth>,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct ModuleHealth {
    pub name: String,
    /// `None` if the module can not be turned off (MODULE-8).
    // Nodes with an older version do not send it.
    #[serde(default)]
    pub enabled: Option<bool>,
    #[serde(flatten)]
    pub health: Health,
}
