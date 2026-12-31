//! All constants of this crate (CODE-1).

use std::time::Duration;

// The node.

/// Where `mise run local:run` offers the API.
pub(crate) const LOCAL_URL: &str = "http://127.0.0.1:9090";
/// Not a parameter, because other processes can see these.
pub(crate) const TOKEN_VARIABLE: &str = "BLCKS_ADMIN_TOKEN";

pub(crate) const CONNECT_TIMEOUT: Duration = Duration::from_secs(10);
/// Until something arrives. Longer than the pauses in the changes of the grocery lists.
pub(crate) const READ_TIMEOUT: Duration = Duration::from_secs(60);

/// The node did not accept the token (API-3).
pub(crate) const NOT_LOGGED_IN: &str = "api.unauthorized";

// Commands.

pub(crate) const MODULE_HELP: &str = "Each module has the commands `health`, `config`, `enable` and `disable` after its \
                                      path, e.g. `mail config` or `login email enable`. `modules` shows the \
                                      modules that can be configured.";

// HTTPS.

/// The path of the module that gets the certificates.
pub(crate) const ACME: &str = "acme";
/// The node gives up a bit earlier.
pub(crate) const CERTIFICATE_TIMEOUT: Duration = Duration::from_secs(5 * 60);
pub(crate) const CERTIFICATE_PAUSE: Duration = Duration::from_secs(3);

// Paths of the API.

pub(crate) const SESSION_PATH: &str = "/v1/session";
pub(crate) const HEALTH_PATH: &str = "/v1/admin/health";
pub(crate) const STATUS_PATH: &str = "/v1/cluster/admin/status";
pub(crate) const USERS_PATH: &str = "/v1/users/admin/accounts";
pub(crate) const CONFIGURATIONS_PATH: &str = "/v1/admin/configuration";
pub(crate) const KEYS_PATH: &str = "/v1/cluster/admin/kv";
