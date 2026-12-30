//! The content of a token, and the details of the health of the module (CODE-2).

use schemars::JsonSchema;
use serde::{Deserialize, Serialize};

/// What a token says. Everybody who has the token can read it.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct Session {
    /// The type of the login module that started it.
    #[serde(rename = "iss")]
    pub(crate) issuer: String,
    /// Who has logged in.
    #[serde(rename = "sub")]
    pub subject: String,
    /// Different for each session.
    #[serde(rename = "jti")]
    pub id: String,
    /// What the login module needs to know about the start of the session.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub started_with: Option<String>,
    /// In seconds since 1970. Only `None` for an app session.
    #[serde(rename = "exp", default, skip_serializing_if = "Option::is_none")]
    pub expires_at: Option<u64>,
    /// Whether this is the session of an app (SECURITY-1).
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub app: bool,
}

// MODULE-4: nothing that is made from the private key itself, not even a hash. Only the public key, which is no
// secret.
/// Only simple values, so that the console shows all of them.
#[derive(Serialize, JsonSchema)]
#[schemars(rename = "SessionAuthorityDetails")]
pub(crate) struct Details {
    /// How the tokens are signed.
    pub(crate) algorithm: &'static str,
    /// Where the private key comes from, and where it is. The key itself is never shown.
    pub(crate) private_key: &'static str,
    pub(crate) private_key_bits: usize,
    /// Checks the tokens, in the encoding of a JWK (base64url). The same on all nodes that accept the
    /// sessions of each other.
    pub(crate) public_key: String,
    /// A short form to compare the nodes, like the one of SSH keys.
    pub(crate) public_key_fingerprint: String,
    pub(crate) public_key_bits: usize,
}
