//! Signs the tokens of all sessions, for all logins of this node that start sessions.

mod authority;
mod constants;

use async_trait::async_trait;
use blcks_module::{Health, HealthStatus, Module, ModuleType};
use schemars::{JsonSchema, Schema, SchemaGenerator};
use serde::Serialize;

pub use self::authority::{EndedSessions, Session, SessionAuthority};
pub use self::constants::SESSION_DURATION;
use self::constants::TYPE;

/// Shows which key this node signs with. The logins sign with the authority itself.
pub struct SessionAuthorityModule(SessionAuthority);

impl SessionAuthorityModule {
    pub const TYPE: ModuleType = TYPE;

    pub fn new(authority: SessionAuthority) -> Self {
        Self(authority)
    }
}

// MODULE-4: nothing that is made from the private key itself, not even a hash. Only the public key, which is no
// secret.
/// Only simple values, so that the console shows all of them.
#[derive(Serialize, JsonSchema)]
#[schemars(rename = "SessionAuthorityDetails")]
struct Details {
    /// How the tokens are signed.
    algorithm: &'static str,
    /// Where the private key comes from, and where it is. The key itself is never shown.
    private_key: &'static str,
    private_key_bits: usize,
    /// Checks the tokens, in the encoding of a JWK (base64url). The same on all nodes that accept the
    /// sessions of each other.
    public_key: String,
    /// A short form to compare the nodes, like the one of SSH keys.
    public_key_fingerprint: String,
    public_key_bits: usize,
}

#[async_trait]
impl Module for SessionAuthorityModule {
    fn module_type(&self) -> ModuleType {
        TYPE
    }

    fn name(&self) -> &'static str {
        "session authority"
    }

    /// Depends on nothing that could fail.
    async fn health(&self) -> Health {
        let details = Details {
            algorithm: "Ed25519",
            private_key: "derived from the secret of the cluster, only in memory",
            private_key_bits: 256,
            public_key: self.0.public_key(),
            public_key_fingerprint: self.0.fingerprint(),
            public_key_bits: 256,
        };
        Health::new(HealthStatus::Healthy, details)
    }

    fn health_schema(&self, generator: &mut SchemaGenerator) -> Schema {
        generator.subschema_for::<Details>()
    }
}

#[cfg(test)]
mod tests {
    use blcks_encryption::Secret;
    use serde_json::Value;

    use super::*;

    async fn details(secret: &str) -> Value {
        let secret = Secret::new(secret.repeat(2)).unwrap();
        let module = SessionAuthorityModule::new(SessionAuthority::derive(&secret));
        serde_json::to_value(module.health().await).unwrap()
    }

    #[tokio::test]
    async fn module_4_shows_the_public_key_but_nothing_of_the_private_one() {
        let health = details("0123456789abcdef").await;
        assert_eq!(health["status"], "healthy");
        let key = |health: &Value, name: &str| {
            let value = &health["details"][name];
            value.as_str().unwrap().to_string()
        };
        assert_eq!(
            key(&health, "private_key"),
            "derived from the secret of the cluster, only in memory"
        );
        // 32 bytes, without padding.
        assert_eq!(key(&health, "public_key").len(), 43);
        let fingerprint = key(&health, "public_key_fingerprint");
        assert!(fingerprint.starts_with("SHA256:") && fingerprint.len() == 50);
        assert_eq!(health["details"].as_object().unwrap().len(), 6);

        // The same after a restart and on the other nodes.
        assert_eq!(details("0123456789abcdef").await, health);
        let other = details("fedcba9876543210").await;
        for name in ["public_key", "public_key_fingerprint"] {
            assert_ne!(key(&other, name), key(&health, name), "{name}");
        }
    }
}
