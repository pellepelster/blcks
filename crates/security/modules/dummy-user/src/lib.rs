//! Allows to log in with credentials that everybody knows, so it must only be used for development.
//! Returns a JWT.

use std::net::IpAddr;

use async_trait::async_trait;
use blcks_authentication::{
    AuthenticationModule, LOGIN, LoginAnswer, LoginError, LoginField, LoginProgress, LoginStep,
    Principal, Role,
};
use blcks_module::{Health, HealthStatus, Module, ModuleGroup, ModuleType};
use blcks_module_session_authority::SessionAuthority;
use schemars::{Schema, SchemaGenerator};

const TYPE: ModuleType = ModuleType::new("dummy-user");

const USER: &str = "user1";
const PASSWORD: &str = "password1";

pub struct DummyUserAuthenticationModule(SessionAuthority);

impl DummyUserAuthenticationModule {
    pub fn new(sessions: SessionAuthority) -> Self {
        Self(sessions)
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
    async fn complete_login(
        &self,
        _: IpAddr,
        answer: LoginAnswer,
    ) -> Result<LoginProgress, LoginError> {
        if (answer.get("username"), answer.get("password")) != (Some(USER), Some(PASSWORD)) {
            return Err(LoginError::Rejected);
        }
        let token = self.0.start(TYPE, USER.to_string(), None);
        Ok(LoginProgress::Finished(token))
    }

    async fn authenticate(&self, token: &[u8]) -> Result<Principal, LoginError> {
        let session = self.0.read(TYPE, token).ok_or(LoginError::Rejected)?;
        Ok(Principal {
            id: session.subject.clone(),
            name: session.subject,
            role: Role::User,
            shared: false,
        })
    }
}

#[cfg(test)]
mod tests {
    use blcks_authentication::Token;
    use blcks_encryption::Secret;
    use blcks_module_session_authority::SESSION_DURATION;

    use super::*;

    const CLIENT: IpAddr = IpAddr::V4(std::net::Ipv4Addr::LOCALHOST);

    fn module() -> DummyUserAuthenticationModule {
        let secret = Secret::new("0123456789abcdef".repeat(2)).unwrap();
        DummyUserAuthenticationModule::new(SessionAuthority::derive(&secret))
    }

    async fn log_in(module: &DummyUserAuthenticationModule) -> Token {
        let answer = [("username", USER), ("password", PASSWORD)].into();
        match module.complete_login(CLIENT, answer).await {
            Ok(LoginProgress::Finished(token)) => token,
            _ => panic!("the login is not finished"),
        }
    }

    #[tokio::test]
    async fn returns_a_token_for_the_right_credentials() {
        let module = module();
        let LoginStep::Form { fields, .. } = module.begin_login().await.unwrap();
        let fields = fields.iter().map(|field| (&*field.name, field.secret));
        let expected = [("username", false), ("password", true)];
        assert_eq!(fields.collect::<Vec<_>>(), expected);

        let token = log_in(&module).await;
        assert_eq!(token.expires_in, Some(SESSION_DURATION));
        let principal = module.authenticate(token.value.as_bytes()).await.unwrap();
        assert_eq!((&*principal.id, principal.role), (USER, Role::User));
        // Also after a restart.
        assert!(
            self::module()
                .authenticate(token.value.as_bytes())
                .await
                .is_ok()
        );
        assert!(module.authenticate(b"other").await.is_err());

        for (user, password) in [
            ("", ""),
            (USER, ""),
            (USER, "password2"),
            ("user2", PASSWORD),
        ] {
            let answer = [("username", user), ("password", password)].into();
            let result = module.complete_login(CLIENT, answer).await;
            assert_eq!(
                result.err(),
                Some(LoginError::Rejected),
                "{user}:{password}"
            );
        }
        let result = module
            .complete_login(CLIENT, [("username", USER)].into())
            .await;
        assert_eq!(result.err(), Some(LoginError::Rejected));
    }
}
