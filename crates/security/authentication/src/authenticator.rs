//! Logs in with all modules of a node, and checks their tokens.

use std::collections::VecDeque;
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use blcks_module::{BoxError, module_key, module_path};
use schemars::JsonSchema;
use serde::Serialize;

use crate::module::{
    AuthenticationModule, LOGIN, LoginAnswer, LoginError, LoginProgress, LoginStep,
};
use crate::principal::Principal;
use crate::token::Token;

/// How many logins can fail within the window, for each way to log in. Not counted for each client,
/// because all of them have the same address as long as the API is only reachable locally.
const MAX_FAILURES: usize = 10;
const WINDOW: Duration = Duration::from_secs(60);

#[derive(Clone, Debug, PartialEq, Eq, Serialize, JsonSchema)]
pub struct LoginInfo {
    /// Unique among all logins.
    pub id: String,
    /// Where the API offers it, below the version, e.g. `login/admin-token`.
    pub(crate) path: String,
    /// Shown to those who can choose between several ways to log in.
    pub(crate) name: &'static str,
}

struct Login {
    info: LoginInfo,
    module: Arc<dyn AuthenticationModule>,
    failures: Failures,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum LoginFailure {
    /// There is no such way to log in.
    Unknown,
    TooManyFailures {
        retry_after: Duration,
    },
    Failed(LoginError),
}

/// All ways to log in to a node.
pub struct Authenticator(Vec<Login>);

impl Authenticator {
    /// The modules are offered in this order. Without one, nothing is accepted. The registry already
    /// checks that their keys are different (MODULE-2). Fails if one has not the group
    /// [`LOGIN`] (MODULE-5).
    pub fn new(modules: Vec<Arc<dyn AuthenticationModule>>) -> Result<Self, BoxError> {
        if let Some(module) = modules.iter().find(|module| module.group() != Some(LOGIN)) {
            let key = module_key(&**module);
            return Err(format!("the module {key} needs the group {LOGIN}").into());
        }
        let logins = modules.into_iter().map(|module| Login {
            info: LoginInfo {
                id: module_key(&*module),
                path: module_path(&*module),
                name: module.name(),
            },
            module,
            failures: Failures::default(),
        });
        Ok(Self(logins.collect()))
    }

    pub fn list(&self) -> Vec<LoginInfo> {
        self.0.iter().map(|login| login.info.clone()).collect()
    }

    pub async fn begin_login(&self, id: &str) -> Result<LoginStep, LoginFailure> {
        let step = self.find(id)?.module.begin_login().await;
        step.map_err(LoginFailure::Failed)
    }

    pub async fn complete_login(
        &self,
        id: &str,
        answer: LoginAnswer,
    ) -> Result<LoginProgress, LoginFailure> {
        let login = self.find(id)?;
        // Counted before the check, so that many at the same time are limited too.
        let now = Instant::now();
        login.failures.add(now)?;
        let result = login.module.complete_login(answer).await;
        if !matches!(result, Err(LoginError::Rejected)) {
            login.failures.remove(now);
        }
        result.map_err(LoginFailure::Failed)
    }

    /// Asks one module after the other, until one accepts the token.
    pub async fn authenticate(&self, token: &[u8]) -> Result<Principal, LoginError> {
        let mut error = LoginError::Rejected;
        for login in &self.0 {
            match login.module.authenticate(token).await {
                Ok(principal) => return Ok(principal),
                // It could belong to this one, so it is not known whether the token is wrong.
                Err(LoginError::Unavailable) => error = LoginError::Unavailable,
                Err(LoginError::Rejected) => {}
            }
        }
        Err(error)
    }

    /// Starts a session of an app (SESSION-1). Rejected if the token can not be used for this.
    pub async fn start_app_session(&self, token: &[u8]) -> Result<Token, LoginError> {
        let mut error = LoginError::Rejected;
        for login in &self.0 {
            match login.module.start_app_session(token).await {
                Ok(token) => return Ok(token),
                Err(LoginError::Unavailable) => error = LoginError::Unavailable,
                Err(LoginError::Rejected) => {}
            }
        }
        Err(error)
    }

    /// Tokens without a session stay valid, e.g. the admin token.
    pub async fn end_session(&self, token: &[u8]) -> Result<(), LoginError> {
        let mut result = Ok(());
        for login in &self.0 {
            result = login.module.end_session(token).await.and(result);
        }
        result
    }

    fn find(&self, id: &str) -> Result<&Login, LoginFailure> {
        let login = self.0.iter().find(|login| login.info.id == id);
        login.ok_or(LoginFailure::Unknown)
    }
}

/// When the last logins failed, the oldest one first.
#[derive(Default)]
struct Failures(Mutex<VecDeque<Instant>>);

impl Failures {
    fn add(&self, now: Instant) -> Result<(), LoginFailure> {
        let mut failures = self.0.lock().unwrap();
        failures.retain(|failure| now.saturating_duration_since(*failure) < WINDOW);
        if let Some(oldest) = failures.front()
            && failures.len() >= MAX_FAILURES
        {
            let retry_after = WINDOW - now.saturating_duration_since(*oldest);
            return Err(LoginFailure::TooManyFailures { retry_after });
        }
        failures.push_back(now);
        Ok(())
    }

    fn remove(&self, time: Instant) {
        let mut failures = self.0.lock().unwrap();
        if let Some(index) = failures.iter().position(|failure| *failure == time) {
            failures.remove(index);
        }
    }
}

#[cfg(test)]
mod tests {
    use async_trait::async_trait;
    use blcks_module::{Health, HealthStatus, Module, ModuleGroup, ModuleType};
    use serde_json::json;

    use super::*;
    use crate::module::LoginField;
    use crate::principal::Role;
    use crate::token::Token;
    use schemars::{Schema, SchemaGenerator};

    /// Its password and its token are its type.
    struct TestModule(&'static str);

    #[async_trait]
    impl Module for TestModule {
        fn module_type(&self) -> ModuleType {
            ModuleType::new(self.0)
        }

        fn group(&self) -> Option<ModuleGroup> {
            (self.0 != "no-group").then_some(LOGIN)
        }

        fn name(&self) -> &'static str {
            "test"
        }

        async fn health(&self) -> Health {
            Health::new(HealthStatus::Healthy, ())
        }

        fn details_schema(&self, generator: &mut SchemaGenerator) -> Schema {
            generator.subschema_for::<()>()
        }
    }

    #[async_trait]
    impl AuthenticationModule for TestModule {
        async fn begin_login(&self) -> Result<LoginStep, LoginError> {
            let fields = vec![LoginField {
                name: "password".to_string(),
                label: "Password".to_string(),
                secret: true,
            }];
            Ok(LoginStep::form(fields))
        }

        async fn complete_login(&self, answer: LoginAnswer) -> Result<LoginProgress, LoginError> {
            let password = answer.get("password").ok_or(LoginError::Rejected)?;
            if password == "next" {
                return Ok(LoginProgress::Next(LoginStep::form(Vec::new())));
            }
            self.authenticate(password.as_bytes()).await?;
            Ok(LoginProgress::Finished(Token {
                value: password.to_string().into(),
                expires_in: None,
            }))
        }

        async fn authenticate(&self, token: &[u8]) -> Result<Principal, LoginError> {
            match token {
                b"unavailable" => Err(LoginError::Unavailable),
                _ if token == self.0.as_bytes() => Ok(Principal {
                    id: self.0.to_string(),
                    name: self.0.to_string(),
                    role: Role::Admin,
                    shared: false,
                }),
                _ => Err(LoginError::Rejected),
            }
        }
    }

    fn authenticator() -> Authenticator {
        Authenticator::new(vec![Arc::new(TestModule("a")), Arc::new(TestModule("b"))]).unwrap()
    }

    const REJECTED: LoginFailure = LoginFailure::Failed(LoginError::Rejected);

    async fn log_in(
        authenticator: &Authenticator,
        id: &str,
        password: &str,
    ) -> Result<String, LoginFailure> {
        let progress = authenticator
            .complete_login(id, [("password", password)].into())
            .await?;
        Ok(match progress {
            LoginProgress::Finished(token) => token.value.to_string(),
            LoginProgress::Next(_) => "next step".to_string(),
        })
    }

    #[tokio::test]
    async fn each_module_accepts_its_own_tokens() {
        let authenticator = authenticator();
        let list = serde_json::to_value(authenticator.list()).unwrap();
        let expected = json!([
            { "id": "a", "path": "login/a", "name": "test" },
            { "id": "b", "path": "login/b", "name": "test" },
        ]);
        assert_eq!(list, expected);
        let step = serde_json::to_value(authenticator.begin_login("a").await.unwrap()).unwrap();
        let fields = json!([{ "name": "password", "label": "Password", "secret": true }]);
        assert_eq!(
            step,
            json!({ "type": "form", "message": null, "fields": fields, "state": null })
        );

        for id in ["a", "b"] {
            let token = log_in(&authenticator, id, id).await.unwrap();
            let principal = authenticator.authenticate(token.as_bytes()).await;
            assert_eq!(principal.unwrap().id, id);
        }
        assert_eq!(log_in(&authenticator, "a", "b").await, Err(REJECTED));
        assert_eq!(
            authenticator.complete_login("a", [].into()).await.err(),
            Some(REJECTED)
        );
        for (token, error) in [
            ("", LoginError::Rejected),
            ("c", LoginError::Rejected),
            ("unavailable", LoginError::Unavailable),
        ] {
            assert_eq!(
                authenticator.authenticate(token.as_bytes()).await,
                Err(error)
            );
        }
        let nothing = Authenticator::new(Vec::new())
            .unwrap()
            .authenticate(b"")
            .await;
        assert_eq!(nothing, Err(LoginError::Rejected));
    }

    #[test]
    fn module_5_all_logins_have_the_same_group() {
        let modules: Vec<Arc<dyn AuthenticationModule>> =
            vec![Arc::new(TestModule("a")), Arc::new(TestModule("no-group"))];
        let error = Authenticator::new(modules).err().unwrap().to_string();
        assert_eq!(error, "the module no-group needs the group login");
    }

    #[tokio::test]
    async fn does_not_know_other_logins() {
        let authenticator = authenticator();
        assert_eq!(
            authenticator.begin_login("other").await,
            Err(LoginFailure::Unknown)
        );
        let result = log_in(&authenticator, "other", "a").await;
        assert_eq!(result, Err(LoginFailure::Unknown));
    }

    #[tokio::test]
    async fn limits_only_failed_logins() {
        let authenticator = authenticator();
        for _ in 0..2 * MAX_FAILURES {
            log_in(&authenticator, "a", "a").await.unwrap();
            let next = log_in(&authenticator, "a", "next").await;
            assert_eq!(next, Ok("next step".to_string()));
            let unavailable = LoginFailure::Failed(LoginError::Unavailable);
            let result = log_in(&authenticator, "a", "unavailable").await;
            assert_eq!(result, Err(unavailable));
        }
        for _ in 0..MAX_FAILURES {
            assert_eq!(log_in(&authenticator, "a", "wrong").await, Err(REJECTED));
        }
        // Otherwise the right one could still be found by trying.
        let result = log_in(&authenticator, "a", "a").await;
        assert!(matches!(result, Err(LoginFailure::TooManyFailures { .. })));
        // Others are not affected, and neither are tokens.
        assert!(log_in(&authenticator, "b", "b").await.is_ok());
        assert!(authenticator.authenticate(b"a").await.is_ok());
    }

    #[test]
    fn failures_are_forgotten_after_some_time() {
        let failures = Failures::default();
        let start = Instant::now();
        for _ in 0..MAX_FAILURES {
            failures.add(start).unwrap();
        }
        let retry_after = Duration::from_secs(1);
        let result = failures.add(start + WINDOW - retry_after);
        assert_eq!(result, Err(LoginFailure::TooManyFailures { retry_after }));
        failures.add(start + WINDOW).unwrap();
    }
}
