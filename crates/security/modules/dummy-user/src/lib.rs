//! Allows to log in with credentials that everybody knows, so it must only be used for development.
//! Returns a JWT.

use std::time::Duration;

use async_trait::async_trait;
use blcks_authentication::{
    AuthenticationModule, LOGIN, LoginAnswer, LoginError, LoginField, LoginProgress, LoginStep,
    Principal, Role, Token,
};
use blcks_encryption::Key;
use blcks_module::{Health, HealthStatus, Module, ModuleGroup, ModuleType};
use jsonwebtoken::{
    Algorithm, DecodingKey, EncodingKey, Header, Validation, decode, encode, get_current_timestamp,
};
use schemars::{Schema, SchemaGenerator};
use serde::{Deserialize, Serialize};

const TYPE: ModuleType = ModuleType::new("dummy-user");

const USER: &str = "user1";
const PASSWORD: &str = "password1";

const TOKEN_DURATION: Duration = Duration::from_secs(8 * 60 * 60);
/// The same module signs and checks the tokens, so it needs no key pair.
const ALGORITHM: Algorithm = Algorithm::HS256;

#[derive(Serialize, Deserialize)]
struct Claims {
    iss: String,
    sub: String,
    iat: u64,
    exp: u64,
}

/// The key only exists in memory, so all tokens end when the node is stopped, and other nodes do not
/// accept them.
pub struct DummyUserAuthenticationModule {
    encoding_key: EncodingKey,
    decoding_key: DecodingKey,
    validation: Validation,
}

impl Default for DummyUserAuthenticationModule {
    fn default() -> Self {
        Self::new()
    }
}

impl DummyUserAuthenticationModule {
    pub fn new() -> Self {
        let key = Key::generate();
        let not_empty = "the key is not empty";
        let mut validation = Validation::new(ALGORITHM);
        validation.set_required_spec_claims(&["exp", "iss", "sub"]);
        validation.set_issuer(&[TYPE]);
        validation.sub = Some(USER.to_string());
        // Only needed if the clock of another computer is used.
        validation.leeway = 0;
        Self {
            encoding_key: EncodingKey::from_secret(key.as_bytes()).expect(not_empty),
            decoding_key: DecodingKey::from_secret(key.as_bytes()).expect(not_empty),
            validation,
        }
    }

    fn sign(&self, algorithm: Algorithm, claims: &impl Serialize) -> String {
        encode(&Header::new(algorithm), claims, &self.encoding_key)
            .expect("the key fits to the algorithm")
    }
}

fn claims(now: u64) -> Claims {
    Claims {
        iss: TYPE.to_string(),
        sub: USER.to_string(),
        iat: now,
        exp: now + TOKEN_DURATION.as_secs(),
    }
}

#[async_trait]
impl Module for DummyUserAuthenticationModule {
    fn module_type(&self) -> ModuleType {
        TYPE
    }

    fn group(&self) -> Option<ModuleGroup> {
        Some(LOGIN)
    }

    fn name(&self) -> &'static str {
        "dummy user"
    }

    /// Depends on nothing that could fail.
    async fn health(&self) -> Health {
        Health::new(HealthStatus::Healthy, ())
    }

    fn details_schema(&self, generator: &mut SchemaGenerator) -> Schema {
        generator.subschema_for::<()>()
    }
}

#[async_trait]
impl AuthenticationModule for DummyUserAuthenticationModule {
    async fn begin_login(&self) -> Result<LoginStep, LoginError> {
        let field = |name: &str, label: &str, secret| LoginField {
            name: name.to_string(),
            label: label.to_string(),
            secret,
        };
        let fields = vec![
            field("username", "User name", false),
            field("password", "Password", true),
        ];
        Ok(LoginStep::form(fields))
    }

    /// Does not need a constant duration, because the credentials are no secret.
    async fn complete_login(&self, answer: LoginAnswer) -> Result<LoginProgress, LoginError> {
        if (answer.get("username"), answer.get("password")) != (Some(USER), Some(PASSWORD)) {
            return Err(LoginError::Rejected);
        }
        Ok(LoginProgress::Finished(Token {
            value: self
                .sign(ALGORITHM, &claims(get_current_timestamp()))
                .into(),
            expires_in: Some(TOKEN_DURATION),
        }))
    }

    async fn authenticate(&self, token: &[u8]) -> Result<Principal, LoginError> {
        let token = decode::<Claims>(token, &self.decoding_key, &self.validation);
        let token = token.map_err(|_| LoginError::Rejected)?;
        Ok(Principal {
            id: token.claims.sub.clone(),
            name: token.claims.sub,
            role: Role::User,
        })
    }
}

#[cfg(test)]
mod tests {
    use blcks_authentication::is_jwt;
    use serde_json::json;

    use super::*;

    async fn log_in(module: &DummyUserAuthenticationModule) -> Token {
        let answer = [("username", USER), ("password", PASSWORD)].into();
        match module.complete_login(answer).await {
            Ok(LoginProgress::Finished(token)) => token,
            _ => panic!("the login is not finished"),
        }
    }

    #[tokio::test]
    async fn returns_a_jwt_for_the_right_credentials() {
        let module = DummyUserAuthenticationModule::new();
        let LoginStep::Form { fields, .. } = module.begin_login().await.unwrap();
        let fields = fields.iter().map(|field| (&*field.name, field.secret));
        let expected = [("username", false), ("password", true)];
        assert_eq!(fields.collect::<Vec<_>>(), expected);

        let token = log_in(&module).await;
        assert!(is_jwt(token.value.as_bytes()));
        assert_eq!(token.expires_in, Some(TOKEN_DURATION));
        let principal = module.authenticate(token.value.as_bytes()).await.unwrap();
        assert_eq!((&*principal.id, principal.role), (USER, Role::User));

        for (user, password) in [
            ("", ""),
            (USER, ""),
            (USER, "password2"),
            ("user2", PASSWORD),
        ] {
            let answer = [("username", user), ("password", password)].into();
            let result = module.complete_login(answer).await;
            assert_eq!(
                result.err(),
                Some(LoginError::Rejected),
                "{user}:{password}"
            );
        }
        let result = module.complete_login([("username", USER)].into()).await;
        assert_eq!(result.err(), Some(LoginError::Rejected));
    }

    #[tokio::test]
    async fn rejects_changed_and_foreign_tokens() {
        let module = DummyUserAuthenticationModule::new();
        let token = log_in(&module).await;
        let foreign = log_in(&DummyUserAuthenticationModule::new()).await;
        let parts: Vec<_> = token.value.split('.').collect();
        let [header, claims, signature] = parts[..] else {
            panic!("a JWT has three parts");
        };
        // {"alg":"none"}
        let none = "eyJhbGciOiJub25lIn0";
        // {"iss":"dummy-user","sub":"user1","exp":9999999999}
        let other = "eyJpc3MiOiJkdW1teS11c2VyIiwic3ViIjoidXNlcjEiLCJleHAiOjk5OTk5OTk5OTl9";
        for wrong in [
            format!("{header}.{other}.{signature}"),
            format!("{header}.{claims}."),
            format!("{header}.{claims}"),
            format!("{none}.{claims}."),
            format!("{none}.{claims}.{signature}"),
            foreign.value.to_string(),
            format!("{USER}:{PASSWORD}"),
            String::new(),
        ] {
            let result = module.authenticate(wrong.as_bytes()).await;
            assert_eq!(result, Err(LoginError::Rejected), "{wrong}");
        }
    }

    /// All of them are signed with the correct key.
    #[tokio::test]
    async fn checks_the_claims_and_the_algorithm() {
        let module = DummyUserAuthenticationModule::new();
        let now = get_current_timestamp();
        let accepts = async |algorithm, claims: serde_json::Value| {
            let token = module.sign(algorithm, &claims);
            module.authenticate(token.as_bytes()).await.is_ok()
        };
        let duration = TOKEN_DURATION.as_secs();
        let valid = json!(claims(now - duration + 60));
        assert!(accepts(ALGORITHM, valid.clone()).await);
        assert!(!accepts(ALGORITHM, json!(claims(now - duration - 1))).await);
        assert!(!accepts(Algorithm::HS512, valid.clone()).await);
        for (claim, value) in [("iss", "other"), ("sub", "user2")] {
            let mut wrong = valid.clone();
            wrong[claim] = value.into();
            assert!(!accepts(ALGORITHM, wrong).await, "{claim}");
        }
        for claim in ["iss", "sub", "exp"] {
            let mut wrong = valid.clone();
            wrong.as_object_mut().unwrap().remove(claim);
            assert!(!accepts(ALGORITHM, wrong).await, "{claim}");
        }
    }
}
