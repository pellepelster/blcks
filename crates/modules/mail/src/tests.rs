//! Uses a small mail server, so that the emails are really sent.

use std::sync::Arc;
use std::time::Duration;

use blcks_module::BoxError;
use blcks_settings::accept;
use serde_json::{Value, json};
use tokio::io::{AsyncBufReadExt, AsyncWriteExt, BufReader};
use tokio::net::TcpListener;
use tokio::sync::mpsc::{UnboundedReceiver, unbounded_channel};
use tokio::time::timeout;

use super::*;

const ADDRESS: &str = "user@example.org";

fn options(port: u16) -> Value {
    json!({
        "enabled": true,
        "host": "127.0.0.1",
        "port": port.to_string(),
        "encryption": "none",
        "from": "blcks <blcks@example.org>",
    })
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
impl ConfigurationSource for TestSettings {
    async fn settings(&self) -> Result<Option<Settings>, BoxError> {
        let values = self.0.lock().unwrap().clone();
        Ok(ENABLED.is_on(&values).then_some(values))
    }
}

fn values(options: &Value) -> Settings {
    let mut settings = vec![ENABLED.setting()];
    settings.extend(CONFIGURATION.settings);
    let changes = accept(&settings, options.as_object().unwrap()).0;
    Settings::default().with(&changes)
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

async fn send(module: &MailModule, address: &str) -> Result<(), MailError> {
    module.send(address, "A subject", "Two\n\nlines\n").await
}

async fn error_of(module: &MailModule) -> Option<String> {
    let health = module.health().await;
    let error = health.details["error"].as_str().map(str::to_string);
    let degraded = health.status == HealthStatus::Degraded;
    assert_eq!(degraded, error.is_some());
    error
}

#[tokio::test]
async fn sends_an_email() {
    let (port, mut received) = mail_server().await;
    let module = MailModule::new(TestSettings::new(&options(port)));
    assert_eq!(module.check_ready().await, Ok(()));
    send(&module, ADDRESS).await.unwrap();
    let mail = next_mail(&mut received).await;
    for line in [
        "RCPT TO:<user@example.org>",
        "Subject: A subject",
        "From: blcks <blcks@example.org>",
        "Two",
        "lines",
    ] {
        assert!(mail.iter().any(|other| other == line), "{line}: {mail:?}");
    }
    assert_eq!(error_of(&module).await, None);
}

#[tokio::test]
async fn sends_nothing_without_the_encryption() {
    let (port, mut received) = mail_server().await;
    let settings = TestSettings::new(&with(options(port), "encryption", "starttls"));
    let module = MailModule::new(settings);
    let error = send(&module, ADDRESS).await.unwrap_err().to_string();
    assert!(error.contains("does not support"), "{error}");
    received.close();
    while let Some(line) = received.recv().await {
        assert!(!line.contains('@') && line != "DATA", "{line}");
    }
}

#[tokio::test]
async fn module_4_health_tells_if_an_email_was_not_sent() {
    let (port, _received) = mail_server().await;
    let settings = TestSettings::new(&options(port));
    let module = MailModule::new(settings.clone());
    // Not the original text, because it contains the address.
    let error = send(&module, "a@example.net").await.unwrap_err();
    assert!(error.to_string().ends_with("answered with the error 550"));
    assert_eq!(error_of(&module).await, Some(error.to_string()));
    // Only the last one counts.
    send(&module, ADDRESS).await.unwrap();
    assert_eq!(error_of(&module).await, None);
    // It does not matter with other settings.
    send(&module, "a@example.net").await.unwrap_err();
    settings.set(&with(options(port), "from", "other@example.org"));
    assert_eq!(error_of(&module).await, None);
    // Possible if two administrators change them at the same time.
    settings.set(&with(options(port), "from", ""));
    let error = error_of(&module).await.unwrap();
    assert!(error.starts_with("The sender "), "{error}");
    let ready = module.check_ready().await;
    assert_eq!(ready, Err(MailError::InvalidSettings));
}

#[tokio::test]
async fn module_6_uses_changed_settings_without_a_restart() {
    let (port, mut received) = mail_server().await;
    let (other_port, mut other) = mail_server().await;
    let settings = TestSettings::new(&options(port));
    let module = MailModule::new(settings.clone());
    send(&module, ADDRESS).await.unwrap();
    next_mail(&mut received).await;
    settings.set(&options(other_port));
    send(&module, ADDRESS).await.unwrap();
    next_mail(&mut other).await;
    // The first one only gets the end of its connection.
    while let Ok(line) = received.try_recv() {
        assert_eq!(line, "QUIT");
    }
}

#[tokio::test]
async fn module_8_sends_nothing_while_it_is_off() {
    let (port, mut received) = mail_server().await;
    let mut off = options(port);
    off["enabled"] = false.into();
    let module = MailModule::new(TestSettings::new(&off));
    assert_eq!(module.check_ready().await, Err(MailError::Off));
    assert_eq!(send(&module, ADDRESS).await, Err(MailError::Off));
    assert!(received.try_recv().is_err());
    assert_eq!(error_of(&module).await, None);
}

#[tokio::test]
async fn api_5_tells_everything_that_is_wrong_with_the_settings() {
    let module = MailModule::new(TestSettings::new(&options(25)));
    let check = async |changes: &[(&str, &str)]| {
        let changes = changes.iter();
        let new = changes.fold(options(25), |new, (name, value)| with(new, name, value));
        let (old, new) = (Settings::default(), values(&new));
        let problems = module.check_configuration(&old, &new).await;
        let fields = problems
            .iter()
            .map(|problem| problem.field().unwrap().to_string());
        fields.collect::<Vec<_>>()
    };
    let encrypted = [("host", "mail.example.org"), ("encryption", "starttls")];
    for valid in [
        &[][..],
        &[("port", "")],
        &[("username", "a"), ("password", "b")],
        &encrypted,
        &[encrypted[0], ("encryption", "tls")],
    ] {
        assert!(check(valid).await.is_empty(), "{valid:?}");
    }
    for (wrong, expected) in [
        (&[("from", "blcks")][..], &["from"][..]),
        (&[("host", "")], &["host"]),
        (&[("port", "0")], &["port"]),
        (&[("port", "65536")], &["port"]),
        // The content and the password could be read by others.
        (&[("host", "mail.example.org")], &["encryption"]),
        (&[("username", "a")], &["password"]),
        (&[("password", "a")], &["username"]),
        // All at once.
        (
            &[("port", "a"), ("host", ""), ("username", "a"), ("from", "")],
            &["port", "host", "password", "from"],
        ),
    ] {
        assert_eq!(check(wrong).await, expected, "{wrong:?}");
    }
    assert!(CONFIGURATION.check().is_ok());
    // Nothing is needed while it is off, so that a part can be saved.
    let old = values(&options(25));
    let off = module.check_configuration(&old, &Settings::default()).await;
    assert!(off.is_empty());
}

#[tokio::test]
async fn another_server_does_not_get_the_password() {
    let old = values(&with(options(25), "password", "private"));
    let module = MailModule::new(TestSettings::new(&options(25)));
    let password = |changes: Value| {
        let changes = changes.as_object().unwrap();
        let mut changes = accept(CONFIGURATION.settings, changes).0;
        module.complete_changes(&old, &mut changes);
        old.with(&changes).text(&PASSWORD)
    };
    assert_eq!(password(json!({ "host": "localhost" })), "");
    assert_eq!(password(json!({ "host": "" })), "");
    let new = json!({ "host": "localhost", "password": "new" });
    assert_eq!(password(new), "new");
    // The same server.
    for same in [json!({ "host": "127.0.0.1" }), json!({ "port": "26" })] {
        assert_eq!(password(same), "private");
    }
}
