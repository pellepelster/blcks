//! All constants of this crate (CODE-1).

use std::time::Duration;

use instant_acme::RetryPolicy;

// The work of the module.

/// How often the settings and the certificate are checked.
pub(crate) const INTERVAL: Duration = Duration::from_secs(5);
/// How long an order can take. Another node takes over after `RESERVATION`.
pub(crate) const ORDER_TIMEOUT: Duration = Duration::from_secs(5 * 60);
pub(crate) const RESERVATION: u64 = 10 * 60;
/// How often the server is asked when it wants the certificate to be renewed.
pub(crate) const RENEWAL_CHECK: u64 = 6 * 60 * 60;
pub(crate) const RENEWAL_CHECK_TIMEOUT: Duration = Duration::from_secs(30);

// The certificate authority.

/// So that all nodes know a proof before the server asks for it.
pub(crate) const REPLICATION_TIME: Duration = Duration::from_secs(if cfg!(test) { 0 } else { 2 });
pub(crate) const RETRIES: RetryPolicy = RetryPolicy::new()
    .initial_delay(Duration::from_secs(1))
    .backoff(1.5)
    .timeout(Duration::from_secs(120));

// The renewal.

pub(crate) const MAX_PAUSE: u64 = 60 * 60;

// The replicated state.

/// The entries of the list `state`.
pub(crate) const CERTIFICATE: &str = "certificate";
pub(crate) const ACCOUNT: &str = "account";
pub(crate) const ORDER: &str = "order";

/// Let's Encrypt allows 5 failures per hour.
pub(crate) const FIRST_DELAY: u64 = 5 * 60;
pub(crate) const MAX_DELAY: u64 = 12 * 60 * 60;

pub(crate) const RESERVED: &str = "another node was faster";
