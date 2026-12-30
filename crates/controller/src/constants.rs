//! All constants of this crate (CODE-1).

use std::net::{IpAddr, Ipv4Addr, Ipv6Addr, SocketAddr};

use std::time::Duration;

// Ended sessions.

/// The name of the list (DATA-5).
pub(crate) const ENDED_SESSIONS: &str = "ended-sessions";

// Signals.

/// Signals within this time belong together, e.g. if a terminal and a script both send one.
pub(crate) const SAME_SIGNAL: Duration = Duration::from_secs(1);

// The rotation of the secret.

pub(crate) const NEXT_STEP: &str = "use the value of `new_cluster_secret` for `cluster_secret` in the config file now, \
                        and remove `new_cluster_secret`";

// Defaults of the command line.

pub(crate) const DEFAULT_LISTEN_ADDRESS: SocketAddr =
    SocketAddr::new(IpAddr::V4(Ipv4Addr::LOCALHOST), 8080);
pub(crate) const DEFAULT_CONTROLLER_DATA_DIR: &str = "blcks-data";
pub(crate) const DEFAULT_API_ADDRESS: SocketAddr =
    SocketAddr::new(IpAddr::V4(Ipv4Addr::LOCALHOST), 9090);
/// Only used while the module for HTTPS is turned on.
pub(crate) const DEFAULT_HTTP_ADDRESS: SocketAddr =
    SocketAddr::new(IpAddr::V6(Ipv6Addr::UNSPECIFIED), 80);
pub(crate) const DEFAULT_HTTPS_ADDRESS: SocketAddr =
    SocketAddr::new(IpAddr::V6(Ipv6Addr::UNSPECIFIED), 443);

// The config file.

pub(crate) const MAX_SIZE: usize = 64 * 1024;
