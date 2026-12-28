//! Uses a small mail server, so that the emails are really sent.

use std::time::Duration;

use tokio::io::{AsyncBufReadExt, AsyncWriteExt, BufReader};
use tokio::net::TcpListener;
use tokio::sync::mpsc::UnboundedReceiver;
use tokio::sync::mpsc::unbounded_channel;
use tokio::time::timeout;

use super::*;

const ADMIN: &str = "admin@example.org";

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

fn module(options: SmtpOptions) -> Arc<EmailAuthenticationModule> {
    let addresses = ["Admin@example.org".to_string()];
    let module = Arc::new(EmailAuthenticationModule::new(&addresses, options).unwrap());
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
    let progress = module.complete_login([(ADDRESS, address)].into()).await;
    match progress {
        Ok(LoginProgress::Next(step)) => step,
        _ => panic!("it needs a code"),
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
    let position = mail
        .iter()
        .position(|line| line == "Your code to log in is:");
    let code = &mail[position.unwrap() + 2];

    let answer = |code: &str| [(STATE, &*state), (CODE, code)].into();
    let wrong = module.complete_login(answer("0000-0000")).await;
    assert!(wrong == Err(LoginError::Rejected));
    let Ok(LoginProgress::Finished(token)) = module.complete_login(answer(code)).await else {
        panic!("the code is not accepted");
    };
    assert_eq!(token.expires_in, Some(SESSION_DURATION));
    let principal = module.authenticate(token.value.as_bytes()).await.unwrap();
    assert_eq!((&*principal.id, principal.role), (ADMIN, Role::Admin));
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
    for address in ["other@example.org", "no address", ADMIN] {
        let mut step = serde_json::to_value(request_code(&module, address).await).unwrap();
        let state = step["state"].take();
        assert_eq!(state.as_str().unwrap().len(), 64);
        steps.push(step);
    }
    assert!(steps[0] == steps[2] && steps[1] == steps[2]);
    // All are sent in order, so there was none for the others.
    let mail = next_mail(&mut received).await;
    assert!(mail.contains(&format!("RCPT TO:<{ADMIN}>")), "{mail:?}");
}

#[tokio::test]
async fn module_6_health_tells_if_an_email_was_not_sent() {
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
    let module = EmailAuthenticationModule::new(&addresses, options(port));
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
        let result = EmailAuthenticationModule::new(&addresses, options);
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
