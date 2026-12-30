//! Sends emails with a mail server.

use std::error::Error as _;
use std::io;
use std::iter::successors;
use std::net::IpAddr;
use std::time::Duration;

use blcks_base::hex;
use blcks_encryption::Key;
use blcks_problem::Problem;
use lettre::message::header::ContentType;
use lettre::message::{Mailbox, Message};
use lettre::transport::smtp::Error;
use lettre::transport::smtp::authentication::Credentials;
use lettre::transport::smtp::client::{CertificateStore, Tls, TlsParameters};
use lettre::{AsyncSmtpTransport, AsyncTransport, Tokio1Executor};
use zeroize::Zeroizing;

use crate::texts;

const TIMEOUT: Duration = Duration::from_secs(10);

#[derive(Clone, Copy, PartialEq, Eq)]
pub(crate) enum Encryption {
    /// Begins without it, and fails if the server does not support it.
    StartTls,
    Tls,
    /// Only possible with a server on the same machine.
    None,
}

/// How to reach the mail server.
#[derive(Clone, PartialEq, Eq)]
pub(crate) struct SmtpOptions {
    pub(crate) host: String,
    /// The usual one of the encryption by default.
    pub(crate) port: Option<u16>,
    pub(crate) encryption: Encryption,
    pub(crate) username: Option<String>,
    pub(crate) password: Option<Zeroizing<String>>,
    /// The sender of the emails.
    pub(crate) from: String,
}

pub(crate) struct Mailer {
    transport: AsyncSmtpTransport<Tokio1Executor>,
    from: Mailbox,
}

impl Mailer {
    /// Fails with everything that is wrong (API-5).
    pub(crate) fn new(options: &SmtpOptions) -> Result<Self, Vec<Problem>> {
        let SmtpOptions {
            host,
            port,
            encryption,
            username,
            password,
            from,
        } = options;
        let mut problems = Vec::new();
        let server = match server(host, *encryption) {
            Ok(server) => Some(server),
            Err(problem) => {
                problems.push(problem);
                None
            }
        };
        let credentials = match (username, password) {
            (Some(username), Some(password)) => {
                Some(Credentials::new(username.clone(), password.to_string()))
            }
            (None, None) => None,
            (Some(_), None) => {
                problems.push(Problem::from(&texts::NO_PASSWORD).needs("username"));
                None
            }
            (None, Some(_)) => {
                problems.push(Problem::from(&texts::NO_USERNAME).needs("password"));
                None
            }
        };
        let from = from.parse::<Mailbox>().ok();
        if from.is_none() {
            problems.push((&texts::INVALID_SENDER).into());
        }
        let (Some((default_port, tls)), Some(from), true) = (server, from, problems.is_empty())
        else {
            return Err(problems);
        };
        let mut transport = AsyncSmtpTransport::<Tokio1Executor>::builder_dangerous(host.clone())
            .port(port.unwrap_or(default_port))
            .tls(tls)
            .timeout(Some(TIMEOUT));
        if let Some(credentials) = credentials {
            transport = transport.credentials(credentials);
        }
        let transport = transport.build();
        Ok(Self { transport, from })
    }

    /// The error contains neither the address nor the content.
    pub(crate) async fn send(
        &self,
        address: &str,
        subject: &str,
        text: &str,
    ) -> Result<(), String> {
        let message = self.message(address, subject, text);
        let message = message.ok_or("the email could not be created")?;
        let sent = self.transport.send(message).await;
        sent.map(|_| ()).map_err(|error| describe(&error))
    }

    fn message(&self, address: &str, subject: &str, text: &str) -> Option<Message> {
        let address = Mailbox::new(None, address.parse().ok()?);
        let random = hex(&Key::generate().as_bytes()[..16]);
        let id = format!("<{random}@{}>", self.from.email.domain());
        let message = Message::builder()
            .from(self.from.clone())
            .to(address)
            .message_id(Some(id))
            .subject(subject)
            .header(ContentType::TEXT_PLAIN);
        message.body(text.to_string()).ok()
    }
}

/// The usual port of the encryption, and how to encrypt the connection.
fn server(host: &str, encryption: Encryption) -> Result<(u16, Tls), Problem> {
    if host.is_empty() {
        return Err((&texts::NO_HOST).into());
    }
    let parameters = || {
        let parameters = TlsParameters::builder(host.to_string());
        // Does not need certificates on the machine.
        let parameters = parameters.certificate_store(CertificateStore::WebpkiRoots);
        (parameters.build_rustls()).map_err(|_| Problem::from(&texts::INVALID_HOST))
    };
    match encryption {
        Encryption::StartTls => Ok((587, Tls::Required(parameters()?))),
        Encryption::Tls => Ok((465, Tls::Wrapper(parameters()?))),
        Encryption::None if is_local(host) => Ok((25, Tls::None)),
        Encryption::None => Err(Problem::from(&texts::ENCRYPTION_NEEDED).needs("host")),
    }
}

fn is_local(host: &str) -> bool {
    host == "localhost" || (host.parse::<IpAddr>()).is_ok_and(|address| address.is_loopback())
}

/// The answers of a mail server often contain the address, so only their number is used.
fn describe(error: &Error) -> String {
    if let Some(status) = error.status() {
        format!("the mail server answered with the error {status}")
    } else if error.is_tls() || is_handshake(error) {
        "the connection to the mail server could not be encrypted, e.g. because its certificate is \
         not trusted"
            .to_string()
    } else if error.is_timeout() {
        "the mail server did not answer in time".to_string()
    } else if error.is_client() {
        "the mail server does not support what is needed, e.g. the encryption".to_string()
    } else {
        "the mail server can not be reached".to_string()
    }
}

/// `rustls` reports a failed handshake as wrong data of the connection.
fn is_handshake(error: &Error) -> bool {
    let causes = successors(
        error.source(),
        |cause: &&(dyn std::error::Error + 'static)| (*cause).source(),
    );
    let mut causes = causes.filter_map(|cause| cause.downcast_ref::<io::Error>());
    causes.any(|cause| cause.kind() == io::ErrorKind::InvalidData)
}
