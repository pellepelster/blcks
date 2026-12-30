//! Logs in with all modules of a node, and checks their tokens.

use std::collections::{HashMap, VecDeque};
use std::net::IpAddr;
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use blcks_base::client_of;
use blcks_module::{BoxError, is_enabled, module_key, module_path};
use schemars::JsonSchema;
use serde::Serialize;

use crate::module::{
    AuthenticationModule, LOGIN, LoginAnswer, LoginError, LoginProgress, LoginStep,
};
use crate::principal::Principal;
use crate::token::Token;

/// How many logins of a client can fail within the window, for each way to log in. Counted for each client, so
/// that nobody can lock out the others.
const MAX_FAILURES: usize = 10;
const WINDOW: Duration = Duration::from_secs(60);
/// So that the memory is limited. More clients are not counted: the limit only slows down attempts, and nobody
/// can guess what is needed to log in anyway.
const MAX_CLIENTS: usize = 10_000;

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

impl Login {
    async fn is_on(&self) -> Result<bool, LoginError> {
        let is_on = is_enabled(&*self.module).await.map_err(|error| {
            eprintln!("could not read if a login is turned on: {error}");
            LoginError::Unavailable
        })?;
        Ok(is_on.unwrap_or(true))
    }

    async fn check_on(&self) -> Result<(), LoginFailure> {
        match self.is_on().await {
            Ok(true) => Ok(()),
            _ => Err(LoginFailure::Failed(LoginError::Unavailable)),
        }
    }

    /// The sessions of a login are not accepted while it is turned off (MODULE-8).
    async fn authenticate(&self, token: &[u8]) -> Result<Principal, LoginError> {
        let principal = self.module.authenticate(token).await?;
        // Only asked for tokens that belong to this one, because this is done for each request.
        let is_on = self.is_on().await?;
        is_on.then_some(principal).ok_or(LoginError::Rejected)
    }

    async fn start_app_session(&self, token: &[u8]) -> Result<Token, LoginError> {
        if !self.is_on().await? {
            return Err(LoginError::Rejected);
        }
        self.module.start_app_session(token).await
    }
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

    /// Those that are not turned off (MODULE-8).
    pub async fn offered(&self) -> Vec<LoginInfo> {
        let mut offered = Vec::new();
        for login in &self.0 {
            // It is not known if there is an error, so an attempt to log in tells it.
            if login.is_on().await != Ok(false) {
                offered.push(login.info.clone());
            }
        }
        offered
    }

    /// All of them, also those that are turned off now.
    pub fn list(&self) -> Vec<LoginInfo> {
        self.0.iter().map(|login| login.info.clone()).collect()
    }

    pub async fn begin_login(&self, id: &str) -> Result<LoginStep, LoginFailure> {
        let login = self.find(id)?;
        login.check_on().await?;
        let step = login.module.begin_login().await;
        step.map_err(LoginFailure::Failed)
    }

    pub async fn complete_login(
        &self,
        id: &str,
        client: IpAddr,
        answer: LoginAnswer,
    ) -> Result<LoginProgress, LoginFailure> {
        let login = self.find(id)?;
        login.check_on().await?;
        // Counted before the check, so that many at the same time are limited too.
        let (client, now) = (client_of(client), Instant::now());
        login.failures.add(client, now)?;
        let result = login.module.complete_login(client, answer).await;
        if !matches!(result, Err(LoginError::Rejected)) {
            login.failures.remove(client, now);
        }
        result.map_err(LoginFailure::Failed)
    }

    /// Asks one module after the other, until one accepts the token.
    pub async fn authenticate(&self, token: &[u8]) -> Result<Principal, LoginError> {
        let mut error = LoginError::Rejected;
        for login in &self.0 {
            match login.authenticate(token).await {
                Ok(principal) => return Ok(principal),
                // It could belong to this one, so it is not known whether the token is wrong.
                Err(LoginError::Unavailable) => error = LoginError::Unavailable,
                Err(LoginError::Rejected) => {}
            }
        }
        Err(error)
    }

    /// Starts a session of an app (SECURITY-1). Rejected if the token can not be used for this.
    pub async fn start_app_session(&self, token: &[u8]) -> Result<Token, LoginError> {
        let mut error = LoginError::Rejected;
        for login in &self.0 {
            match login.start_app_session(token).await {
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

/// When the last logins of each client failed, the oldest one first. Never has clients without any.
#[derive(Default)]
struct Failures(Mutex<HashMap<IpAddr, VecDeque<Instant>>>);

impl Failures {
    fn add(&self, client: IpAddr, now: Instant) -> Result<(), LoginFailure> {
        let is_recent = |failure: &Instant| now.saturating_duration_since(*failure) < WINDOW;
        let mut clients = self.0.lock().unwrap();
        if !clients.contains_key(&client) && clients.len() >= MAX_CLIENTS {
            // Only then, because it takes some time.
            clients.retain(|_, failures| failures.back().is_some_and(is_recent));
            if clients.len() >= MAX_CLIENTS {
                return Ok(());
            }
        }
        let failures = clients.entry(client).or_default();
        failures.retain(is_recent);
        if let Some(oldest) = failures.front()
            && failures.len() >= MAX_FAILURES
        {
            let retry_after = WINDOW - now.saturating_duration_since(*oldest);
            return Err(LoginFailure::TooManyFailures { retry_after });
        }
        failures.push_back(now);
        Ok(())
    }

    fn remove(&self, client: IpAddr, time: Instant) {
        let mut clients = self.0.lock().unwrap();
        let Some(failures) = clients.get_mut(&client) else {
            return;
        };
        if let Some(index) = failures.iter().position(|failure| *failure == time) {
            failures.remove(index);
        }
        if failures.is_empty() {
            clients.remove(&client);
        }
    }
}

#[cfg(test)]
mod tests {
    use std::net::Ipv4Addr;

    use async_trait::async_trait;
    use blcks_module::{
        EnabledSetting, Health, HealthStatus, Module, ModuleGroup, ModuleType, SettingsSource,
    };
    use blcks_settings::Settings;
    use serde_json::json;

    use super::*;
    use crate::module::LoginField;
    use crate::principal::Role;
    use crate::token::Token;
    use schemars::{Schema, SchemaGenerator};

    static ON: EnabledSetting = EnabledSetting::new("On", "", false);
    static IS_ON: Mutex<Option<bool>> = Mutex::new(None);

    /// Whether the module `switch` is on, or an error.
    struct TestSettings;

    #[async_trait]
    impl SettingsSource for TestSettings {
        async fn settings(&self) -> Result<Option<Settings>, BoxError> {
            let is_on = IS_ON.lock().unwrap().ok_or("not readable")?;
            Ok(is_on.then(Settings::default))
        }
    }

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

        fn enabled_setting(&self) -> Option<&'static EnabledSetting> {
            (self.0 == "switch").then_some(&ON)
        }

        fn settings_source(&self) -> Option<&dyn SettingsSource> {
            Some(&TestSettings)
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

        async fn complete_login(
            &self,
            _: IpAddr,
            answer: LoginAnswer,
        ) -> Result<LoginProgress, LoginError> {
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

    const ADDRESS: IpAddr = IpAddr::V4(Ipv4Addr::LOCALHOST);
    const REJECTED: LoginFailure = LoginFailure::Failed(LoginError::Rejected);

    async fn log_in(
        authenticator: &Authenticator,
        id: &str,
        password: &str,
    ) -> Result<String, LoginFailure> {
        let progress = authenticator
            .complete_login(id, ADDRESS, [("password", password)].into())
            .await?;
        Ok(match progress {
            LoginProgress::Finished(token) => token.value.to_string(),
            LoginProgress::Next(_) => "next step".to_string(),
        })
    }

    #[tokio::test]
    async fn module_8_a_login_that_is_off_is_not_offered_or_accepted() {
        let logins: Vec<Arc<dyn AuthenticationModule>> =
            vec![Arc::new(TestModule("a")), Arc::new(TestModule("switch"))];
        let logins = Authenticator::new(logins).unwrap();
        let unavailable = LoginFailure::Failed(LoginError::Unavailable);
        let both = ["a", "switch"];
        for (is_on, offered, attempt, session) in [
            (Some(true), &both[..], None, None),
            (
                Some(false),
                &both[..1],
                Some(unavailable),
                Some(LoginError::Rejected),
            ),
            (
                None,
                &both[..],
                Some(unavailable),
                Some(LoginError::Unavailable),
            ),
        ] {
            *IS_ON.lock().unwrap() = is_on;
            let ids: Vec<_> = (logins.offered().await)
                .into_iter()
                .map(|login| login.id)
                .collect();
            assert_eq!(ids, offered);
            assert_eq!(logins.list().len(), 2);
            let begin = logins.begin_login("switch").await;
            assert_eq!(begin.err(), attempt);
            let complete = log_in(&logins, "switch", "switch").await;
            assert_eq!(complete.err(), attempt);
            assert_eq!(logins.authenticate(b"switch").await.err(), session);
            // The others still work.
            assert!(logins.authenticate(b"a").await.is_ok());
            assert!(log_in(&logins, "a", "a").await.is_ok());
        }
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
            authenticator
                .complete_login("a", ADDRESS, [].into())
                .await
                .err(),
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
        // Other clients can still log in.
        let other = IpAddr::V4(Ipv4Addr::new(192, 0, 2, 1));
        let answer = [("password", "a")].into();
        assert!(
            authenticator
                .complete_login("a", other, answer)
                .await
                .is_ok()
        );
        // Others are not affected, and neither are tokens.
        assert!(log_in(&authenticator, "b", "b").await.is_ok());
        assert!(authenticator.authenticate(b"a").await.is_ok());
    }

    #[test]
    fn failures_are_forgotten_after_some_time() {
        let failures = Failures::default();
        let start = Instant::now();
        for _ in 0..MAX_FAILURES {
            failures.add(ADDRESS, start).unwrap();
        }
        let retry_after = Duration::from_secs(1);
        let result = failures.add(ADDRESS, start + WINDOW - retry_after);
        assert_eq!(result, Err(LoginFailure::TooManyFailures { retry_after }));
        failures.add(ADDRESS, start + WINDOW).unwrap();
        failures.remove(ADDRESS, start + WINDOW);
        assert!(failures.0.lock().unwrap().is_empty());
    }

    #[test]
    fn many_clients_neither_use_up_the_memory_nor_lock_out_others() {
        let failures = Failures::default();
        let start = Instant::now();
        let client = |number: usize| IpAddr::V4(Ipv4Addr::from_bits(number.try_into().unwrap()));
        for number in 0..MAX_CLIENTS {
            failures.add(client(number), start).unwrap();
        }
        for _ in 0..2 * MAX_FAILURES {
            failures.add(client(MAX_CLIENTS), start).unwrap();
        }
        assert_eq!(failures.0.lock().unwrap().len(), MAX_CLIENTS);
        failures.add(client(MAX_CLIENTS), start + WINDOW).unwrap();
        assert_eq!(failures.0.lock().unwrap().len(), 1);
    }
}
