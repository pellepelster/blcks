//! All constants of this crate (CODE-1).

use std::time::Duration;

// Kinds of encryption.

pub(crate) const STARTTLS: &str = "starttls";
pub(crate) const TLS: &str = "tls";
pub(crate) const NONE: &str = "none";

// The mail server.

pub(crate) const TIMEOUT: Duration = Duration::from_secs(10);
