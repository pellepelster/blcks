//! Allows to log in with the admin token of the config file, which allows everything. It is a bearer
//! token itself, so it can also be used without a login.

use std::net::IpAddr;

use async_trait::async_trait;
use blcks_authentication::{
    AuthenticationModule, LOGIN, LoginAnswer, LoginError, LoginField, LoginProgress, LoginStep,
    Principal, Role, Token,
};
use blcks_encryption::Secret;
use blcks_module::{Health, HealthStatus, Module, ModuleGroup, ModuleType};
use schemars::{Schema, SchemaGenerator};
use subtle::ConstantTimeEq;

const TYPE: ModuleType = ModuleType::new("admin-token");

const TOKEN: &str = "token";

pub struct AdminTokenAuthenticationModule {
    admin_token: Secret,
}

impl AdminTokenAuthenticationModule {
    pub fn new(admin_token: Secret) -> Self {
        Self { admin_token }
    }
}

#[async_trait]
impl Module for AdminTokenAuthenticationModule {
    fn module_type(&self) -> ModuleType {
        TYPE
    }

    fn group(&self) -> Option<ModuleGroup> {
        Some(LOGIN)
    }

    fn name(&self) -> &'static str {
        "admin token"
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
impl AuthenticationModule for AdminTokenAuthenticationModule {
    async fn begin_login(&self) -> Result<LoginStep, LoginError> {
        let fields = vec![LoginField {
            name: TOKEN.to_string(),
            label: "Admin token".to_string(),
            secret: true,
        }];
        Ok(LoginStep::form(fields))
    }

    /// Returns the admin token itself.
    async fn complete_login(
        &self,
        _: IpAddr,
        answer: LoginAnswer,
    ) -> Result<LoginProgress, LoginError> {
        // It never contains spaces, but they are easily copied with it.
        let token = answer.get(TOKEN).ok_or(LoginError::Rejected)?.trim();
        self.authenticate(token.as_bytes()).await?;
        Ok(LoginProgress::Finished(Token {
            value: token.to_string().into(),
            expires_in: None,
        }))
    }

    async fn authenticate(&self, token: &[u8]) -> Result<Principal, LoginError> {
        if !bool::from(token.ct_eq(self.admin_token.as_bytes())) {
            return Err(LoginError::Rejected);
        }
        Ok(Principal {
            id: "admin".to_string(),
            name: "admin".to_string(),
            role: Role::Admin,
            shared: true,
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const CLIENT: IpAddr = IpAddr::V4(std::net::Ipv4Addr::LOCALHOST);

    const ADMIN_TOKEN: &str = "0123456789abcdef0123456789abcdef";

    fn module() -> AdminTokenAuthenticationModule {
        AdminTokenAuthenticationModule::new(Secret::new(ADMIN_TOKEN.to_string()).unwrap())
    }

    #[tokio::test]
    async fn accepts_only_the_admin_token() {
        let principal = module().authenticate(ADMIN_TOKEN.as_bytes()).await.unwrap();
        assert_eq!((&*principal.id, principal.role), ("admin", Role::Admin));
        assert_eq!(principal.account(), None);

        let longer = format!("{ADMIN_TOKEN}0");
        let changed = ADMIN_TOKEN.replace('f', "e");
        for wrong in [
            "",
            &ADMIN_TOKEN[1..],
            &longer,
            &changed,
            &ADMIN_TOKEN.to_uppercase(),
        ] {
            let result = module().authenticate(wrong.as_bytes()).await;
            assert_eq!(result, Err(LoginError::Rejected));
        }
    }

    #[tokio::test]
    async fn a_login_returns_the_admin_token() {
        let LoginStep::Form { fields, .. } = module().begin_login().await.unwrap();
        let [field] = &fields[..] else {
            panic!("it needs one field");
        };
        assert!(field.secret);
        let log_in = async |token: &str| {
            module()
                .complete_login(CLIENT, [(&*field.name, token)].into())
                .await
        };
        for right in [ADMIN_TOKEN, &format!(" {ADMIN_TOKEN}\n")] {
            let Ok(LoginProgress::Finished(token)) = log_in(right).await else {
                panic!("the login is not finished");
            };
            assert_eq!(token.value.as_str(), ADMIN_TOKEN);
            assert_eq!(token.expires_in, None);
        }
        for wrong in ["", "wrong", "0123456789abcdef 0123456789abcdef"] {
            assert_eq!(log_in(wrong).await.err(), Some(LoginError::Rejected));
        }
        let empty = module().complete_login(CLIENT, [].into()).await;
        assert_eq!(empty.err(), Some(LoginError::Rejected));
    }
}
