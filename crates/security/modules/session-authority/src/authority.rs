//! Signs the tokens of all sessions. The key is made from the secret of the cluster, so sessions survive a
//! restart, and all nodes accept them. All sessions end when the secret is changed.

use std::time::Duration;

use async_trait::async_trait;
use base64ct::{Base64Unpadded, Base64UrlUnpadded, Encoding};
use blcks_authentication::Token;
use blcks_encryption::{Key, Secret};
use blcks_module::{BoxError, ModuleType};
use ed25519_dalek::pkcs8::EncodePrivateKey;
use ed25519_dalek::{SigningKey, VerifyingKey};
use hkdf::Hkdf;
use jsonwebtoken::{
    Algorithm, DecodingKey, EncodingKey, Header, Validation, decode, encode, get_current_timestamp,
};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use uuid::Uuid;

pub const SESSION_DURATION: Duration = Duration::from_secs(8 * 60 * 60);
/// With Ed25519.
const ALGORITHM: Algorithm = Algorithm::EdDSA;

/// What a token says. Everybody who has the token can read it.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct Session {
    /// The type of the login module that started it.
    #[serde(rename = "iss")]
    issuer: String,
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

/// Contains copies of a private key that never expires, so it only exists in memory. All clones have the same
/// key pair.
#[derive(Clone)]
pub struct SessionAuthority {
    encoding_key: EncodingKey,
    decoding_key: DecodingKey,
    public_key: VerifyingKey,
}

impl SessionAuthority {
    pub fn derive(secret: &Secret) -> Self {
        // Different from all other keys that are made from the secret.
        let key = Key::new(|key| {
            Hkdf::<Sha256>::new(Some(b"blcks/v1"), secret.as_bytes())
                .expand(b"session-tokens ed25519", key)
                .expect("32 bytes is a valid HKDF-SHA256 output length");
        });
        let private_key = SigningKey::from_bytes(key.as_bytes());
        let public_key = private_key.verifying_key();
        let encoded = private_key.to_pkcs8_der().expect("the key is complete");
        Self {
            encoding_key: EncodingKey::from_ed_der(encoded.as_bytes()),
            decoding_key: DecodingKey::from_ed_der(public_key.as_bytes()),
            public_key,
        }
    }

    pub(crate) fn public_key(&self) -> String {
        Base64UrlUnpadded::encode_string(self.public_key.as_bytes())
    }

    pub(crate) fn fingerprint(&self) -> String {
        let hash = Sha256::digest(self.public_key.as_bytes());
        format!("SHA256:{}", Base64Unpadded::encode_string(&hash))
    }

    pub fn start(
        &self,
        issuer: ModuleType,
        subject: String,
        started_with: Option<String>,
    ) -> Token {
        let session = Session {
            issuer: issuer.to_string(),
            subject,
            id: new_id(),
            started_with,
            expires_at: Some(get_current_timestamp() + SESSION_DURATION.as_secs()),
            app: false,
        };
        Token {
            value: self.sign(&session).into(),
            expires_in: Some(SESSION_DURATION),
        }
    }

    /// Starts a session of an app for whom this session belongs to, which does not expire (SECURITY-1). `None`
    /// if it is itself one of an app.
    pub fn start_app(&self, session: &Session) -> Option<Token> {
        if session.app {
            return None;
        }
        let session = Session {
            id: new_id(),
            expires_at: None,
            app: true,
            ..session.clone()
        };
        Some(Token {
            value: self.sign(&session).into(),
            expires_in: None,
        })
    }

    /// `None` if the token was not signed for this login module, or the session has expired. It could have
    /// been ended before.
    pub fn read(&self, issuer: ModuleType, token: &[u8]) -> Option<Session> {
        let mut validation = Validation::new(ALGORITHM);
        validation.set_required_spec_claims(&["iss", "sub"]);
        validation.set_issuer(&[issuer]);
        validation.leeway = 0;
        let token = decode::<Session>(token, &self.decoding_key, &validation).ok()?;
        let session = token.claims;
        // Only the session of an app never expires.
        (session.app == session.expires_at.is_none()).then_some(session)
    }

    fn sign(&self, claims: &impl Serialize) -> String {
        encode(&Header::new(ALGORITHM), claims, &self.encoding_key)
            .expect("the key fits to the algorithm")
    }
}

/// Starts with a letter (NAMING-1).
fn new_id() -> String {
    format!("s{}", Uuid::new_v4().simple())
}

/// Sessions that ended before they expire, on all nodes. A token alone does not tell this.
#[async_trait]
pub trait EndedSessions: Send + Sync + 'static {
    async fn add(&self, session: &Session) -> Result<(), BoxError>;

    /// Called for each request, so it has to be fast.
    async fn contains(&self, session: &Session) -> Result<bool, BoxError>;
}

#[cfg(test)]
mod tests {
    use serde_json::{Value, json};

    use super::*;
    use blcks_authentication::is_jwt;

    const EMAIL: ModuleType = ModuleType::new("email");
    const OTHER: ModuleType = ModuleType::new("other");

    fn authority(secret: &str) -> SessionAuthority {
        SessionAuthority::derive(&Secret::new(secret.repeat(2)).unwrap())
    }

    fn first() -> SessionAuthority {
        authority("0123456789abcdef")
    }

    #[test]
    fn sessions_survive_a_restart_but_not_another_secret() {
        let token = first().start(EMAIL, "ada".to_string(), Some("a".to_string()));
        assert!(is_jwt(token.value.as_bytes()));
        assert_eq!(token.expires_in, Some(SESSION_DURATION));
        // The key is made again, as after a restart or on another node.
        let session = first().read(EMAIL, token.value.as_bytes()).unwrap();
        assert_eq!(session.subject, "ada");
        assert_eq!(session.started_with.as_deref(), Some("a"));
        let same = first().start(EMAIL, "ada".to_string(), None);
        assert_ne!(
            first().read(EMAIL, same.value.as_bytes()).unwrap().id,
            session.id
        );

        assert_eq!(first().read(OTHER, token.value.as_bytes()), None);
        let changed = authority("fedcba9876543210");
        assert_eq!(changed.read(EMAIL, token.value.as_bytes()), None);
        // The secret itself is not the key.
        let key = SigningKey::from_bytes(b"0123456789abcdef0123456789abcdef");
        let key = EncodingKey::from_ed_der(key.to_pkcs8_der().unwrap().as_bytes());
        let wrong = encode(&Header::new(ALGORITHM), &session, &key).unwrap();
        assert_eq!(first().read(EMAIL, wrong.as_bytes()), None);
        // Everybody can know the public key, so it must not be accepted as a shared one.
        let public_key = first().public_key;
        let key = EncodingKey::from_secret(public_key.as_bytes()).unwrap();
        let wrong = encode(&Header::new(Algorithm::HS256), &session, &key).unwrap();
        assert_eq!(first().read(EMAIL, wrong.as_bytes()), None);
    }

    #[test]
    fn security_1_the_session_of_an_app_does_not_expire() {
        let token = first().start(EMAIL, "ada".to_string(), Some("a".to_string()));
        let session = first().read(EMAIL, token.value.as_bytes()).unwrap();
        let app = first().start_app(&session).unwrap();
        assert_eq!(app.expires_in, None);
        let of_app = first().read(EMAIL, app.value.as_bytes()).unwrap();
        assert!(of_app.app && of_app.expires_at.is_none() && of_app.id != session.id);
        assert_eq!(of_app.subject, "ada");
        assert_eq!(of_app.started_with, session.started_with);
        assert_eq!(first().read(OTHER, app.value.as_bytes()), None);
        assert!(first().start_app(&of_app).is_none());
    }

    #[test]
    fn rejects_changed_tokens() {
        let token = first().start(EMAIL, "ada".to_string(), None).value;
        let parts: Vec<_> = token.split('.').collect();
        let [header, claims, signature] = parts[..] else {
            panic!("a JWT has three parts");
        };
        // {"alg":"none"}
        let none = "eyJhbGciOiJub25lIn0";
        // {"iss":"email","sub":"eve","jti":"s","exp":9999999999}
        let other = "eyJpc3MiOiJlbWFpbCIsInN1YiI6ImV2ZSIsImp0aSI6InMiLCJleHAiOjk5OTk5OTk5OTl9";
        for wrong in [
            format!("{header}.{other}.{signature}"),
            format!("{header}.{claims}."),
            format!("{header}.{claims}"),
            format!("{none}.{claims}."),
            format!("{none}.{other}."),
            format!("{none}.{claims}.{signature}"),
            String::new(),
        ] {
            assert_eq!(first().read(EMAIL, wrong.as_bytes()), None, "{wrong}");
        }
    }

    /// All of them are signed with the correct key.
    #[test]
    fn checks_the_claims() {
        let accepts = |claims: &Value| {
            let token = first().sign(claims);
            first().read(EMAIL, token.as_bytes()).is_some()
        };
        let now = get_current_timestamp();
        let valid = json!({ "iss": "email", "sub": "ada", "jti": "s1", "exp": now + 60 });
        assert!(accepts(&valid));
        for (claim, value) in [("iss", json!("other")), ("exp", json!(now - 1))] {
            let mut wrong = valid.clone();
            wrong[claim] = value;
            assert!(!accepts(&wrong), "{claim}");
        }
        let app = json!({ "iss": "email", "sub": "ada", "jti": "s1", "app": true });
        assert!(accepts(&app));
        let mut expires = app.clone();
        expires["exp"] = json!(now + 60);
        assert!(!accepts(&expires));
        for claim in ["iss", "sub", "jti", "exp"] {
            let mut wrong = valid.clone();
            wrong.as_object_mut().unwrap().remove(claim);
            assert!(!accepts(&wrong), "{claim}");
        }
    }
}
