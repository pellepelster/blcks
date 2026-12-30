//! What the module stores, and the details of its health (CODE-2).

use schemars::JsonSchema;
use serde::{Deserialize, Serialize};

/// Never shown or logged, because it has the private key.
#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
pub(crate) struct Stored {
    pub(crate) domain: String,
    pub(crate) server: String,
    /// In the PEM format, first the one of the domain.
    pub(crate) chain: String,
    pub(crate) private_key: String,
}

/// The credentials contain a private key, so they are never shown or logged.
#[derive(Clone, Serialize, Deserialize)]
pub(crate) struct Account {
    pub(crate) server: String,
    pub(crate) email: String,
    pub(crate) credentials: String,
}

/// The order that a node works on, or why the last one failed.
#[derive(Clone, Serialize, Deserialize)]
pub(crate) struct Order {
    pub(crate) node: String,
    pub(crate) domain: String,
    pub(crate) server: String,
    /// Until then, nobody else begins with one. In seconds since 1970.
    pub(crate) until: u64,
    /// How many failed one after the other.
    pub(crate) failures: u32,
    pub(crate) error: Option<String>,
}

/// Never has the private key.
#[derive(Default, Serialize, JsonSchema)]
pub(crate) struct AcmeDetails {
    pub(crate) domain: Option<String>,
    /// Null if there is no certificate yet, otherwise e.g. `2026-01-31T12:00:00Z`.
    pub(crate) valid_until: Option<String>,
    pub(crate) renewed_at: Option<String>,
    /// Why there is no new certificate, or why a port can not be used.
    pub(crate) error: Option<String>,
}
