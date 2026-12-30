use std::collections::HashMap;
use std::time::Duration;

use tokio::sync::mpsc::{UnboundedReceiver, UnboundedSender, unbounded_channel};
use tokio::time::timeout;

use blcks_authentication::Token;
use blcks_encryption::Secret;
use blcks_module_session_authority::SESSION_DURATION;
use blcks_settings::{SettingName, accept};
use serde_json::{Value, json};

use super::*;

const CLIENT: IpAddr = IpAddr::V4(std::net::Ipv4Addr::LOCALHOST);

const ADMIN: &str = "admin@example.org";

fn authority() -> SessionAuthority {
    SessionAuthority::derive(&Secret::new("0123456789abcdef".repeat(2)).unwrap())
}

/// The ids of the ended sessions, or an error.
struct TestEnded(Mutex<Option<HashSet<String>>>);

#[async_trait]
impl EndedSessions for TestEnded {
    async fn add(&self, session: &Session) -> Result<(), BoxError> {
        let mut ended = self.0.lock().unwrap();
        ended
            .as_mut()
            .ok_or("no majority")?
            .insert(session.id.clone());
        Ok(())
    }

    async fn contains(&self, session: &Session) -> Result<bool, BoxError> {
        let ended = self.0.lock().unwrap();
        Ok(ended.as_ref().ok_or("not readable")?.contains(&session.id))
    }
}

fn options() -> Value {
    json!({ "enabled": true, "addresses": "Admin@example.org" })
}

fn with(mut options: Value, name: &str, value: &str) -> Value {
    options[name] = value.into();
    options
}

/// The settings of the cluster, without a cluster.
#[derive(Clone)]
struct TestSettings(Arc<Mutex<Settings>>);

impl TestSettings {
    fn new(options: &Value) -> Self {
        Self(Arc::new(Mutex::new(values(options))))
    }

    fn set(&self, options: &Value) {
        *self.0.lock().unwrap() = values(options);
    }
}

#[async_trait]
impl SettingsSource for TestSettings {
    async fn settings(&self) -> Result<Option<Settings>, BoxError> {
        let values = self.0.lock().unwrap().clone();
        Ok(ENABLED.is_on(&values).then_some(values))
    }
}

fn values(options: &Value) -> Settings {
    let mut settings = vec![ENABLED.setting()];
    settings.extend(SETTINGS.settings);
    let changes = accept(&settings, options.as_object().unwrap()).unwrap();
    Settings::default().with(&changes)
}

const USER: &str = "user@example.org";

/// The value of their sessions by the address of the users, or an error.
#[derive(Default)]
struct TestUsers(Mutex<Option<HashMap<String, String>>>);

impl TestUsers {
    fn set(&self, users: &[(&str, &str)]) {
        let users = users
            .iter()
            .map(|(address, sessions)| (address.to_string(), sessions.to_string()));
        *self.0.lock().unwrap() = Some(users.collect());
    }
}

#[async_trait]
impl UserDirectory for TestUsers {
    async fn find(&self, address: &str) -> Result<Option<KnownUser>, BoxError> {
        let users = self.0.lock().unwrap();
        let sessions = users.as_ref().ok_or("not readable")?.get(address).cloned();
        Ok(sessions.map(|sessions| KnownUser {
            id: format!("id of {address}"),
            sessions,
        }))
    }
}

fn module(mail: &Arc<TestMail>) -> Arc<EmailAuthenticationModule> {
    let users = Arc::new(TestUsers::default());
    users.set(&[(USER, "a")]);
    module_with(mail, TestSettings::new(&options()), users)
}

fn module_with(
    mail: &Arc<TestMail>,
    settings: TestSettings,
    users: Arc<TestUsers>,
) -> Arc<EmailAuthenticationModule> {
    let module = EmailAuthenticationModule::new(settings, mail.clone(), authority());
    let module = Arc::new(module.with_users(users));
    tokio::spawn(module.clone().start());
    module
}

/// Remembers the emails in place of sending them.
struct TestMail {
    /// Why it is not ready.
    error: Mutex<Option<MailError>>,
    sent: UnboundedSender<Vec<String>>,
}

#[async_trait]
impl MailSender for TestMail {
    async fn check_ready(&self) -> Result<(), MailError> {
        self.error.lock().unwrap().clone().map_or(Ok(()), Err)
    }

    async fn send(&self, address: &str, subject: &str, text: &str) -> Result<(), MailError> {
        self.check_ready().await?;
        let mut lines = vec![format!("To: {address}"), subject.to_string()];
        lines.extend(text.lines().map(str::to_string));
        self.sent.send(lines).unwrap();
        Ok(())
    }
}

/// Also returns the lines of all emails.
fn test_mail() -> (Arc<TestMail>, UnboundedReceiver<Vec<String>>) {
    let (sent, received) = unbounded_channel();
    let error = Mutex::default();
    (Arc::new(TestMail { error, sent }), received)
}

async fn next_mail(received: &mut UnboundedReceiver<Vec<String>>) -> Vec<String> {
    let mail = timeout(Duration::from_secs(10), received.recv()).await;
    mail.unwrap().unwrap()
}

async fn request_code(module: &EmailAuthenticationModule, address: &str) -> LoginStep {
    let progress = module
        .complete_login(CLIENT, [(ADDRESS, address)].into())
        .await;
    match progress {
        Ok(LoginProgress::Next(step)) => step,
        _ => panic!("it needs a code"),
    }
}

fn code_of(mail: &[String]) -> &str {
    let position = mail
        .iter()
        .position(|line| line == "Your code to log in is:");
    &mail[position.unwrap() + 2]
}

/// Asks for a code, and returns the token for it.
async fn log_in(
    module: &EmailAuthenticationModule,
    received: &mut UnboundedReceiver<Vec<String>>,
    address: &str,
) -> Result<Token, LoginError> {
    let state = state_of(request_code(module, address).await);
    let mail = next_mail(received).await;
    let recipient = format!("To: {address}");
    assert!(mail.contains(&recipient), "{mail:?}");
    let answer = [(STATE, &*state), (CODE, code_of(&mail))].into();
    match module.complete_login(CLIENT, answer).await? {
        LoginProgress::Finished(token) => Ok(token),
        LoginProgress::Next(_) => panic!("the login is not finished"),
    }
}

fn state_of(step: LoginStep) -> String {
    let LoginStep::Form { state, .. } = step;
    state.expect("it has a state")
}

#[tokio::test]
async fn logs_in_with_the_code_of_the_email() {
    let (mail_module, mut received) = test_mail();
    let module = module(&mail_module);
    let first = serde_json::to_value(module.begin_login().await.unwrap()).unwrap();
    assert_eq!(first["fields"][0]["name"], ADDRESS);

    let state = state_of(request_code(&module, " ADMIN@Example.org ").await);
    let mail = next_mail(&mut received).await;
    let has = |line: &str| assert!(mail.iter().any(|other| other == line), "{line}: {mail:?}");
    has("To: admin@example.org");
    has("Your code for solidblocks");
    let code = code_of(&mail);

    let answer = |code: &str| [(STATE, &*state), (CODE, code)].into();
    let wrong = module.complete_login(CLIENT, answer("0000-0000")).await;
    assert!(wrong == Err(LoginError::Rejected));
    let Ok(LoginProgress::Finished(token)) = module.complete_login(CLIENT, answer(code)).await
    else {
        panic!("the code is not accepted");
    };
    assert_eq!(token.expires_in, Some(SESSION_DURATION));
    let principal = module.authenticate(token.value.as_bytes()).await.unwrap();
    assert_eq!((&*principal.name, principal.role), (ADMIN, Role::Admin));
    assert_eq!(principal.account(), Some(&*account_id(ADMIN)));
    for other in ["", &*state, code] {
        let result = module.authenticate(other.as_bytes()).await;
        assert_eq!(result, Err(LoginError::Rejected));
    }
    assert_eq!(module.health().await.status, HealthStatus::Healthy);
}

#[tokio::test]
async fn does_not_tell_who_can_log_in() {
    let (mail_module, mut received) = test_mail();
    let module = module(&mail_module);
    let mut steps = Vec::new();
    for address in ["other@example.org", "no address", ADMIN, USER] {
        let mut step = serde_json::to_value(request_code(&module, address).await).unwrap();
        let state = step["state"].take();
        assert_eq!(state.as_str().unwrap().len(), 64);
        steps.push(step);
    }
    assert!(steps.iter().all(|step| *step == steps[0]));
    // All are sent in order, so there was none for the others.
    let mail = next_mail(&mut received).await;
    assert!(mail.contains(&format!("To: {ADMIN}")), "{mail:?}");
    let mail = next_mail(&mut received).await;
    assert!(mail.contains(&format!("To: {USER}")), "{mail:?}");
}

#[tokio::test]
async fn module_4_nobody_gets_a_code_without_the_mail_server() {
    let (mail_module, mut received) = test_mail();
    let module = module(&mail_module);
    let token = log_in(&module, &mut received, ADMIN).await.unwrap();
    let error = async || module.health().await.details["error"].clone();
    assert_eq!(error().await, Value::Null);

    *mail_module.error.lock().unwrap() = Some(MailError::Off);
    assert_eq!(module.health().await.status, HealthStatus::Degraded);
    assert_eq!(error().await, "the mail server is turned off");
    let result = module.begin_login().await;
    assert_eq!(result.err(), Some(LoginError::Unavailable));
    // The same for all addresses, so it does not tell which ones are known.
    for address in [ADMIN, USER, "other@example.org", "no address"] {
        let answer = [(ADDRESS, address)].into();
        let result = module.complete_login(CLIENT, answer).await;
        assert_eq!(result.err(), Some(LoginError::Unavailable), "{address}");
    }
    // The sessions stay.
    let principal = module.authenticate(token.value.as_bytes()).await.unwrap();
    assert_eq!(principal.role, Role::Admin);
}

#[tokio::test]
async fn module_6_rejects_wrong_settings() {
    let (mail_module, _received) = test_mail();
    let module = module(&mail_module);
    let (on, off) = (values(&options()), Settings::default());
    let check = async |old: &Settings, addresses: &str| {
        let new = values(&with(options(), "addresses", addresses));
        module.check_settings(old, &new).await.join(" ")
    };
    for valid in [ADMIN, "a@example.org,, B@example.org ,"] {
        assert_eq!(check(&off, valid).await, "", "{valid}");
    }
    for (wrong, expected) in [
        (" , ", "Administrators: at least one"),
        ("a@example.org, b", "Administrators: it has to be"),
    ] {
        let problem = check(&on, wrong).await;
        assert!(problem.starts_with(expected), "{problem}");
    }
    assert!(SETTINGS.check().is_ok());

    // It can not be turned on without the mail server, but everything else can be changed.
    *mail_module.error.lock().unwrap() = Some(MailError::Off);
    assert_eq!(check(&off, ADMIN).await, "The mail server is turned off.");
    assert_eq!(check(&on, ADMIN).await, "");
    let problems = module.check_settings(&on, &off).await;
    assert_eq!(problems, Vec::<String>::new());
    *mail_module.error.lock().unwrap() = Some(MailError::InvalidSettings);
    let problem = check(&off, ADMIN).await;
    assert!(problem.contains("mail server are not valid"), "{problem}");
}

#[tokio::test]
async fn removes_the_settings_of_the_mail_server_of_older_versions() {
    let (mail_module, _received) = test_mail();
    let module = module(&mail_module);
    let mut changes = accept(
        &[ENABLED.setting()],
        json!({"enabled": true}).as_object().unwrap(),
    );
    module.complete_changes(&Settings::default(), changes.as_mut().unwrap());
    let changes = changes.unwrap();
    assert_eq!(changes[&EnabledSetting::NAME], Some(true.into()));
    assert_eq!(changes[&SettingName::new("password")], None);
    assert!(!changes.contains_key(&SettingName::new("addresses")));
}

#[tokio::test]
async fn module_6_uses_changed_settings_without_a_restart() {
    let (mail_module, mut received) = test_mail();
    let settings = TestSettings::new(&options());
    let users = Arc::new(TestUsers::default());
    users.set(&[]);
    let module = module_with(&mail_module, settings.clone(), users);
    let token = log_in(&module, &mut received, ADMIN).await.unwrap();
    let authenticate = async || module.authenticate(token.value.as_bytes()).await;
    assert_eq!(authenticate().await.unwrap().role, Role::Admin);

    settings.set(&with(options(), "addresses", "new@example.org"));
    assert_eq!(authenticate().await, Err(LoginError::Rejected));
    log_in(&module, &mut received, "new@example.org")
        .await
        .unwrap();
}

#[tokio::test]
async fn module_8_sends_nothing_while_it_is_off() {
    let (mail_module, mut received) = test_mail();
    let settings = TestSettings::new(&options());
    let users = Arc::new(TestUsers::default());
    users.set(&[]);
    let module = module_with(&mail_module, settings.clone(), users);
    let token = log_in(&module, &mut received, ADMIN).await.unwrap();
    let mut off = options();
    off["enabled"] = false.into();
    settings.set(&off);
    let result = module
        .complete_login(CLIENT, [(ADDRESS, ADMIN)].into())
        .await;
    assert_eq!(result.err(), Some(LoginError::Rejected));
    let result = module.authenticate(token.value.as_bytes()).await;
    assert_eq!(result, Err(LoginError::Rejected));
    assert_eq!(module.health().await.status, HealthStatus::Healthy);
    // A session can still be ended.
    module.end_session(token.value.as_bytes()).await.unwrap();
    settings.set(&options());
    let result = module.authenticate(token.value.as_bytes()).await;
    assert_eq!(result, Err(LoginError::Rejected));
}

#[tokio::test]
async fn module_9_only_the_addresses_of_the_settings_are_administrators() {
    let (mail_module, mut received) = test_mail();
    let users = Arc::new(TestUsers::default());
    // An administrator can also be in the list.
    users.set(&[(USER, "a"), (ADMIN, "a")]);
    let module = module_with(&mail_module, TestSettings::new(&options()), users.clone());
    let user = log_in(&module, &mut received, USER).await.unwrap();
    let admin = log_in(&module, &mut received, ADMIN).await.unwrap();
    let user = module.authenticate(user.value.as_bytes()).await.unwrap();
    let expected = Principal {
        id: format!("id of {USER}"),
        name: USER.to_string(),
        role: Role::User,
        shared: false,
    };
    assert_eq!(user, expected);
    users.set(&[]);
    let admin = module.authenticate(admin.value.as_bytes()).await.unwrap();
    assert_eq!((&*admin.name, admin.role), (ADMIN, Role::Admin));
}

#[tokio::test]
async fn a_session_ends_when_the_user_is_deleted_or_signed_out() {
    let (mail_module, mut received) = test_mail();
    let users = Arc::new(TestUsers::default());
    let all = [(USER, "a"), ("other@example.org", "a")];
    users.set(&all);
    let module = module_with(&mail_module, TestSettings::new(&options()), users.clone());
    let token = log_in(&module, &mut received, USER).await.unwrap();
    let other = log_in(&module, &mut received, "other@example.org")
        .await
        .unwrap();
    let role = async |token: &Token| {
        let principal = module.authenticate(token.value.as_bytes()).await;
        principal.map(|principal| principal.role)
    };
    for changed in [&all[1..], &[(USER, "b"), all[1]]] {
        users.set(changed);
        assert_eq!(role(&token).await, Err(LoginError::Rejected));
        assert_eq!(role(&other).await, Ok(Role::User));
        users.set(&all);
        assert_eq!(role(&token).await, Ok(Role::User));
    }
    // It is not known whether the token is wrong.
    *users.0.lock().unwrap() = None;
    assert_eq!(role(&token).await, Err(LoginError::Unavailable));
    users.set(&all);

    module.end_session(token.value.as_bytes()).await.unwrap();
    assert_eq!(role(&token).await, Err(LoginError::Rejected));
    assert_eq!(role(&other).await, Ok(Role::User));
}

#[tokio::test]
async fn security_1_an_app_session_ends_with_the_user_and_has_only_their_rights() {
    let (mail_module, mut received) = test_mail();
    let users = Arc::new(TestUsers::default());
    users.set(&[(USER, "a")]);
    let module = module_with(&mail_module, TestSettings::new(&options()), users.clone());
    let role = async |token: &Token| {
        let principal = module.authenticate(token.value.as_bytes()).await;
        principal.map(|principal| principal.role)
    };
    let start = async |token: &Token| module.start_app_session(token.value.as_bytes()).await;
    let user = log_in(&module, &mut received, USER).await.unwrap();
    let other_session = log_in(&module, &mut received, USER).await.unwrap();
    let admin = log_in(&module, &mut received, ADMIN).await.unwrap();
    let apps = [start(&user).await.unwrap(), start(&admin).await.unwrap()];
    assert_eq!(role(&admin).await, Ok(Role::Admin));
    for app in &apps {
        assert_eq!(app.expires_in, None);
        assert_eq!(role(app).await, Ok(Role::User));
        assert_eq!(start(app).await.err(), Some(LoginError::Rejected));
        // A logout does not end it.
        module.end_session(app.value.as_bytes()).await.unwrap();
        assert_eq!(role(app).await, Ok(Role::User));
    }
    let principals = [&admin, &apps[1]].map(|token| module.authenticate(token.value.as_bytes()));
    let [first, second] = principals;
    assert_eq!(first.await.unwrap().id, second.await.unwrap().id);
    // The end of the first session does not matter either.
    module.end_session(user.value.as_bytes()).await.unwrap();
    assert_eq!(start(&user).await.err(), Some(LoginError::Rejected));
    assert_eq!(role(&apps[0]).await, Ok(Role::User));

    for changed in [&[][..], &[(USER, "b")]] {
        users.set(changed);
        assert_eq!(role(&apps[0]).await, Err(LoginError::Rejected));
        let result = start(&other_session).await;
        assert_eq!(result.err(), Some(LoginError::Rejected));
        assert_eq!(role(&apps[1]).await, Ok(Role::User));
    }
    let ended = Arc::new(TestEnded(Mutex::new(Some(HashSet::new()))));
    let other = other_node("other@example.org", &users, &ended);
    let result = other.authenticate(apps[1].value.as_bytes()).await;
    assert_eq!(result, Err(LoginError::Rejected));
}

#[tokio::test]
async fn a_code_is_not_accepted_if_the_user_was_deleted_since() {
    let (mail_module, mut received) = test_mail();
    let users = Arc::new(TestUsers::default());
    users.set(&[(USER, "a")]);
    let module = module_with(&mail_module, TestSettings::new(&options()), users.clone());
    let state = state_of(request_code(&module, USER).await);
    let mail = next_mail(&mut received).await;
    users.set(&[]);
    let answer = [(STATE, &*state), (CODE, code_of(&mail))].into();
    let result = module.complete_login(CLIENT, answer).await;
    assert_eq!(result.err(), Some(LoginError::Rejected));

    // The same for all addresses, so it does not tell which ones are known.
    *users.0.lock().unwrap() = None;
    for address in [ADMIN, USER, "other@example.org", "no address"] {
        let result = module
            .complete_login(CLIENT, [(ADDRESS, address)].into())
            .await;
        assert_eq!(result.err(), Some(LoginError::Unavailable), "{address}");
    }
}

/// Another node, or the same one after a restart.
fn other_node(
    administrators: &str,
    users: &Arc<TestUsers>,
    ended: &Arc<TestEnded>,
) -> EmailAuthenticationModule {
    let settings = TestSettings::new(&with(options(), "addresses", administrators));
    EmailAuthenticationModule::new(settings, test_mail().0, authority())
        .with_users(users.clone())
        .with_ended_sessions(ended.clone())
}

#[tokio::test]
async fn sessions_survive_a_restart_but_only_until_they_are_ended() {
    let (mail_module, mut received) = test_mail();
    let users = Arc::new(TestUsers::default());
    users.set(&[(USER, "a")]);
    let ended = Arc::new(TestEnded(Mutex::new(Some(HashSet::new()))));
    let settings = TestSettings::new(&options());
    let module = EmailAuthenticationModule::new(settings, mail_module, authority())
        .with_users(users.clone())
        .with_ended_sessions(ended.clone());
    let module = Arc::new(module);
    tokio::spawn(module.clone().start());
    let role = async |module: &EmailAuthenticationModule, token: &Token| {
        let principal = module.authenticate(token.value.as_bytes()).await;
        principal.map(|principal| principal.role)
    };
    let user = log_in(&module, &mut received, USER).await.unwrap();
    let admin = log_in(&module, &mut received, ADMIN).await.unwrap();
    let restarted = other_node(ADMIN, &users, &ended);
    assert_eq!(role(&restarted, &user).await, Ok(Role::User));
    assert_eq!(role(&restarted, &admin).await, Ok(Role::Admin));
    // Only somebody who is still an administrator there.
    let other = other_node("other@example.org", &users, &ended);
    assert_eq!(role(&other, &admin).await, Err(LoginError::Rejected));

    module.end_session(user.value.as_bytes()).await.unwrap();
    for node in [&*module, &restarted, &other_node(ADMIN, &users, &ended)] {
        assert_eq!(role(node, &user).await, Err(LoginError::Rejected));
        assert_eq!(role(node, &admin).await, Ok(Role::Admin));
    }

    // Without a majority, it still ends on this node.
    let ended_before = ended.0.lock().unwrap().take();
    let result = module.end_session(admin.value.as_bytes()).await;
    assert_eq!(result, Err(LoginError::Unavailable));
    assert_eq!(role(&module, &admin).await, Err(LoginError::Rejected));
    // It is not known whether it was ended.
    assert_eq!(role(&restarted, &admin).await, Err(LoginError::Unavailable));
    *ended.0.lock().unwrap() = ended_before;
    // The other nodes are told later.
    let told = async {
        while role(&restarted, &admin).await.is_ok() {
            tokio::time::sleep(Duration::from_millis(10)).await;
        }
    };
    timeout(Duration::from_secs(10), told).await.unwrap();
    assert_eq!(role(&module, &admin).await, Err(LoginError::Rejected));
    module.end_session(b"unknown").await.unwrap();
}

#[tokio::test]
async fn others_can_not_use_up_the_codes_of_an_address() {
    let (mail_module, mut received) = test_mail();
    let module = module(&mail_module);
    let ask = async |client: [u8; 4]| {
        let answer = [(ADDRESS, ADMIN)].into();
        let result = module.complete_login(client.into(), answer).await;
        assert!(matches!(result, Ok(LoginProgress::Next(_))));
    };
    for _ in 0..5 {
        ask([203, 0, 113, 9]).await;
    }
    for _ in 0..3 {
        next_mail(&mut received).await;
    }
    ask([192, 0, 2, 1]).await;
    let mail = next_mail(&mut received).await;
    assert!(mail.contains(&format!("To: {ADMIN}")), "{mail:?}");
}
