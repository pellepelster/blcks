//! Uses a small mail server, so that the emails are really sent.

use std::collections::HashMap;
use std::time::Duration;

use tokio::io::{AsyncBufReadExt, AsyncWriteExt, BufReader};
use tokio::net::TcpListener;
use tokio::sync::mpsc::UnboundedReceiver;
use tokio::sync::mpsc::unbounded_channel;
use tokio::time::timeout;

use blcks_authentication::Token;
use blcks_encryption::Secret;
use blcks_module_session_authority::SESSION_DURATION;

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

fn options(port: u16) -> SmtpOptions {
    SmtpOptions {
        host: "127.0.0.1".to_string(),
        port: Some(port),
        encryption: Encryption::None,
        username: None,
        password: None,
        from: "blcks <blcks@example.org>".to_string(),
    }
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

fn module(options: SmtpOptions) -> Arc<EmailAuthenticationModule> {
    let users = Arc::new(TestUsers::default());
    users.set(&[(USER, "a")]);
    module_with(options, users)
}

fn module_with(options: SmtpOptions, users: Arc<TestUsers>) -> Arc<EmailAuthenticationModule> {
    let addresses = ["Admin@example.org".to_string()];
    let module = EmailAuthenticationModule::new(&addresses, options, authority()).unwrap();
    let module = Arc::new(module.with_users(users));
    tokio::spawn(module.clone().start());
    module
}

/// Rejects recipients at `example.net`. Returns all lines of the clients.
async fn mail_server() -> (u16, UnboundedReceiver<String>) {
    let listener = TcpListener::bind(("127.0.0.1", 0)).await.unwrap();
    let port = listener.local_addr().unwrap().port();
    let (lines, received) = unbounded_channel();
    tokio::spawn(async move {
        loop {
            let (stream, _) = listener.accept().await.unwrap();
            let mut stream = BufReader::new(stream);
            stream.write_all(b"220 test\r\n").await.unwrap();
            let mut in_message = false;
            let mut line = String::new();
            while stream.read_line(&mut line).await.unwrap_or(0) > 0 {
                let command = line.trim_end().to_string();
                line.clear();
                let answer = match &command[..] {
                    "." => "250 ok",
                    _ if in_message => "",
                    "DATA" => "354 go on",
                    "QUIT" => "221 bye",
                    _ if command.contains("example.net") => "550 <a@example.net> is unknown",
                    _ => "250 ok",
                };
                in_message = command == "DATA" || in_message && command != ".";
                if !answer.is_empty() {
                    let answer = format!("{answer}\r\n");
                    stream.write_all(answer.as_bytes()).await.unwrap();
                }
                lines.send(command).unwrap();
            }
        }
    });
    (port, received)
}

/// Returns the lines of the next email.
async fn next_mail(received: &mut UnboundedReceiver<String>) -> Vec<String> {
    let mut lines = Vec::new();
    let read = async {
        while lines.last().is_none_or(|line| line != ".") {
            lines.push(received.recv().await.unwrap());
        }
    };
    timeout(Duration::from_secs(10), read).await.unwrap();
    lines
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
    received: &mut UnboundedReceiver<String>,
    address: &str,
) -> Result<Token, LoginError> {
    let state = state_of(request_code(module, address).await);
    let mail = next_mail(received).await;
    let recipient = format!("RCPT TO:<{address}>");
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

async fn error_of(module: &EmailAuthenticationModule) -> String {
    let wait = async {
        loop {
            let health = module.health().await;
            if let Some(error) = health.details["error"].as_str() {
                assert_eq!(health.status, HealthStatus::Degraded);
                return error.to_string();
            }
            tokio::time::sleep(Duration::from_millis(10)).await;
        }
    };
    timeout(Duration::from_secs(10), wait).await.unwrap()
}

#[tokio::test]
async fn logs_in_with_the_code_of_the_email() {
    let (port, mut received) = mail_server().await;
    let module = module(options(port));
    let first = serde_json::to_value(module.begin_login().await.unwrap()).unwrap();
    assert_eq!(first["fields"][0]["name"], ADDRESS);

    let state = state_of(request_code(&module, " ADMIN@Example.org ").await);
    let mail = next_mail(&mut received).await;
    let has = |line: &str| assert!(mail.iter().any(|other| other == line), "{line}: {mail:?}");
    has("RCPT TO:<admin@example.org>");
    has("Subject: Your code for solidblocks");
    has("From: blcks <blcks@example.org>");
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
    let (port, mut received) = mail_server().await;
    let module = module(options(port));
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
    assert!(mail.contains(&format!("RCPT TO:<{ADMIN}>")), "{mail:?}");
    let mail = next_mail(&mut received).await;
    assert!(mail.contains(&format!("RCPT TO:<{USER}>")), "{mail:?}");
}

#[tokio::test]
async fn module_4_health_tells_if_an_email_was_not_sent() {
    let (port, mut received) = mail_server().await;
    let encrypted = SmtpOptions {
        encryption: Encryption::StartTls,
        ..options(port)
    };
    let encrypted = module(encrypted);
    request_code(&encrypted, ADMIN).await;
    let error = error_of(&encrypted).await;
    assert!(error.contains("does not support"), "{error}");
    // Nothing was sent without the encryption.
    received.close();
    while let Some(line) = received.recv().await {
        assert!(!line.contains('@') && line != "DATA", "{line}");
    }

    let (port, mut received) = mail_server().await;
    let addresses = ["a@example.net".to_string(), ADMIN.to_string()];
    let module = EmailAuthenticationModule::new(&addresses, options(port), authority());
    let module = Arc::new(module.unwrap());
    tokio::spawn(module.clone().start());
    request_code(&module, "a@example.net").await;
    // Not the original text, because it contains the address.
    let error = error_of(&module).await;
    assert!(error.ends_with("answered with the error 550"), "{error}");
    // Only the last one counts.
    request_code(&module, ADMIN).await;
    next_mail(&mut received).await;
    let recovered = async {
        while module.health().await.status != HealthStatus::Healthy {
            tokio::time::sleep(Duration::from_millis(10)).await;
        }
    };
    timeout(Duration::from_secs(10), recovered).await.unwrap();
}

#[tokio::test]
async fn rejects_wrong_settings() {
    let problem = |addresses: &[&str], change: fn(&mut SmtpOptions)| {
        let mut options = options(25);
        change(&mut options);
        let addresses: Vec<_> = addresses.iter().map(ToString::to_string).collect();
        let result = EmailAuthenticationModule::new(&addresses, options, authority());
        result.err().map(|InvalidSetting(setting, _)| setting)
    };
    let admin = &[ADMIN][..];
    assert_eq!(problem(admin, |_| {}), None);
    assert_eq!(problem(&[], |_| {}), Some("addresses"));
    assert_eq!(problem(&[ADMIN, "admin"], |_| {}), Some("addresses"));
    let wrong_sender = |options: &mut SmtpOptions| options.from = "blcks".to_string();
    assert_eq!(problem(admin, wrong_sender), Some("from"));
    let no_host = |options: &mut SmtpOptions| options.host.clear();
    assert_eq!(problem(admin, no_host), Some("host"));
    // The code and the password could be read by others.
    let remote = |options: &mut SmtpOptions| options.host = "mail.example.org".to_string();
    assert_eq!(problem(admin, remote), Some("encryption"));
    let encrypted = |options: &mut SmtpOptions| {
        options.host = "mail.example.org".to_string();
        options.encryption = Encryption::StartTls;
    };
    assert_eq!(problem(admin, encrypted), None);
    let no_password = |options: &mut SmtpOptions| options.username = Some("a".to_string());
    assert_eq!(problem(admin, no_password), Some("password"));
    let no_username = |options: &mut SmtpOptions| options.password = Some("a".to_string().into());
    assert_eq!(problem(admin, no_username), Some("username"));
}

#[tokio::test]
async fn module_9_only_the_addresses_of_the_config_file_are_administrators() {
    let (port, mut received) = mail_server().await;
    let users = Arc::new(TestUsers::default());
    // An administrator can also be in the list.
    users.set(&[(USER, "a"), (ADMIN, "a")]);
    let module = module_with(options(port), users.clone());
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
    let (port, mut received) = mail_server().await;
    let users = Arc::new(TestUsers::default());
    let all = [(USER, "a"), ("other@example.org", "a")];
    users.set(&all);
    let module = module_with(options(port), users.clone());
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
    let (port, mut received) = mail_server().await;
    let users = Arc::new(TestUsers::default());
    users.set(&[(USER, "a")]);
    let module = module_with(options(port), users.clone());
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
    let other = other_node(&["other@example.org"], &users, &ended);
    let result = other.authenticate(apps[1].value.as_bytes()).await;
    assert_eq!(result, Err(LoginError::Rejected));
}

#[tokio::test]
async fn a_code_is_not_accepted_if_the_user_was_deleted_since() {
    let (port, mut received) = mail_server().await;
    let users = Arc::new(TestUsers::default());
    users.set(&[(USER, "a")]);
    let module = module_with(options(port), users.clone());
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
    administrators: &[&str],
    users: &Arc<TestUsers>,
    ended: &Arc<TestEnded>,
) -> EmailAuthenticationModule {
    let addresses: Vec<_> = administrators.iter().map(ToString::to_string).collect();
    let module = EmailAuthenticationModule::new(&addresses, options(25), authority()).unwrap();
    module
        .with_users(users.clone())
        .with_ended_sessions(ended.clone())
}

#[tokio::test]
async fn sessions_survive_a_restart_but_only_until_they_are_ended() {
    let (port, mut received) = mail_server().await;
    let users = Arc::new(TestUsers::default());
    users.set(&[(USER, "a")]);
    let ended = Arc::new(TestEnded(Mutex::new(Some(HashSet::new()))));
    let addresses = [ADMIN.to_string()];
    let module = EmailAuthenticationModule::new(&addresses, options(port), authority()).unwrap();
    let module = module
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
    let restarted = other_node(&[ADMIN], &users, &ended);
    assert_eq!(role(&restarted, &user).await, Ok(Role::User));
    assert_eq!(role(&restarted, &admin).await, Ok(Role::Admin));
    // Only somebody who is still an administrator there.
    let other = other_node(&["other@example.org"], &users, &ended);
    assert_eq!(role(&other, &admin).await, Err(LoginError::Rejected));

    module.end_session(user.value.as_bytes()).await.unwrap();
    for node in [&*module, &restarted, &other_node(&[ADMIN], &users, &ended)] {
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
    let (port, mut received) = mail_server().await;
    let module = module(options(port));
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
    assert!(mail.contains(&format!("RCPT TO:<{ADMIN}>")), "{mail:?}");
}
