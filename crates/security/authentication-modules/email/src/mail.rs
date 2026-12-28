//! Sends the emails.

use std::error::Error as _;
use std::io;
use std::iter::successors;
use std::net::IpAddr;
use std::time::Duration;

use blcks_encryption::Key;
use lettre::message::header::ContentType;
use lettre::message::{Mailbox, Message};
use lettre::transport::smtp::Error;
use lettre::transport::smtp::authentication::Credentials;
use lettre::transport::smtp::client::{CertificateStore, Tls, TlsParameters};
use lettre::{Address, AsyncSmtpTransport, AsyncTransport, Tokio1Executor};
use zeroize::Zeroizing;

const TIMEOUT: Duration = Duration::from_secs(10);

const SUBJECT: &str = "Your code for solidblocks";

/// The name of a setting, and what is wrong with it. Never contains the value.
#[derive(Debug, PartialEq, Eq)]
pub struct InvalidSetting(pub &'static str, pub &'static str);

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum Encryption {
    /// Begins without it, and fails if the server does not support it.
    #[default]
    StartTls,
    Tls,
    /// Only possible with a server on the same machine.
    None,
}

/// How to reach the mail server.
pub struct SmtpOptions {
    pub host: String,
    /// The usual one of the encryption by default.
    pub port: Option<u16>,
    pub encryption: Encryption,
    pub username: Option<String>,
    pub password: Option<Zeroizing<String>>,
    /// The sender of the emails.
    pub from: String,
}

/// Returns it in the form that is compared.
pub(crate) fn parse_address(address: &str) -> Option<String> {
    let address: Address = address.trim().to_lowercase().parse().ok()?;
    Some(address.to_string())
}

pub(crate) struct Mailer {
    transport: AsyncSmtpTransport<Tokio1Executor>,
    from: Mailbox,
}

impl Mailer {
    pub(crate) fn new(options: SmtpOptions) -> Result<Self, InvalidSetting> {
        let SmtpOptions {
            host,
            port,
            encryption,
            username,
            password,
            from,
        } = options;
        let from: Mailbox = (from.parse()).map_err(|_| {
            InvalidSetting(
                "from",
                "expected an email address, e.g. `blcks@example.org`",
            )
        })?;
        if host.is_empty() {
            return Err(InvalidSetting("host", "it is empty"));
        }
        let parameters = || {
            let parameters = TlsParameters::builder(host.clone());
            // Does not need certificates on the machine.
            let parameters = parameters.certificate_store(CertificateStore::WebpkiRoots);
            (parameters.build_rustls()).map_err(|_| InvalidSetting("host", "expected a host name"))
        };
        let (default_port, tls) = match encryption {
            Encryption::StartTls => (587, Tls::Required(parameters()?)),
            Encryption::Tls => (465, Tls::Wrapper(parameters()?)),
            Encryption::None if is_local(&host) => (25, Tls::None),
            Encryption::None => {
                let problem = "only possible if the mail server is on the same machine";
                return Err(InvalidSetting("encryption", problem));
            }
        };
        let mut transport = AsyncSmtpTransport::<Tokio1Executor>::builder_dangerous(host)
            .port(port.unwrap_or(default_port))
            .tls(tls)
            .timeout(Some(TIMEOUT));
        match (username, password) {
            (Some(username), Some(password)) => {
                let credentials = Credentials::new(username, password.to_string());
                transport = transport.credentials(credentials);
            }
            (None, None) => {}
            (Some(_), None) => return Err(InvalidSetting("password", "it is missing")),
            (None, Some(_)) => return Err(InvalidSetting("username", "it is missing")),
        }
        let transport = transport.build();
        Ok(Self { transport, from })
    }

    /// The error contains neither the address nor the code.
    pub(crate) async fn send(&self, address: &str, code: &str) -> Result<(), String> {
        let message = self.message(address, code);
        let message = message.ok_or("the email could not be created")?;
        let sent = self.transport.send(message).await;
        sent.map(|_| ()).map_err(|error| describe(&error))
    }

    fn message(&self, address: &str, code: &str) -> Option<Message> {
        let address = Mailbox::new(None, address.parse().ok()?);
        let random: String = Key::generate().as_bytes()[..16]
            .iter()
            .map(|byte| format!("{byte:02x}"))
            .collect();
        let id = format!("<{random}@{}>", self.from.email.domain());
        let text = format!(
            "Your code to log in is:\n\n{code}\n\nIt is valid for 15 minutes, and can only be used \
             once. If you did not ask for it, ignore this email, and do not tell anybody the \
             code.\n"
        );
        let message = Message::builder()
            .from(self.from.clone())
            .to(address)
            .message_id(Some(id))
            .subject(SUBJECT)
            .header(ContentType::TEXT_PLAIN);
        message.body(text).ok()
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
