//! The content of the config file (CODE-2).

use std::path::PathBuf;

use serde::Deserialize;
use zeroize::Zeroizing;

/// Only what the node needs to start or join its cluster, and the admin token (SETTINGS-4). Everything is optional
/// here, because parameters can replace it.
#[derive(Default, Deserialize)]
#[serde(deny_unknown_fields)]
pub(crate) struct Config {
    pub(crate) cluster_secret: Option<Zeroizing<String>>,
    pub(crate) new_cluster_secret: Option<Zeroizing<String>>,
    pub(crate) admin_token: Option<Zeroizing<String>>,
    pub(crate) controller_id: Option<String>,
    pub(crate) controller_data_dir: Option<PathBuf>,
    pub(crate) cluster_listen: Option<String>,
    pub(crate) cluster_advertise_address: Option<String>,
    #[serde(default)]
    pub(crate) cluster_peers: Vec<String>,
}
