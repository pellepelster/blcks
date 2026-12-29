//! Allows to log in with a code that is sent by email, to the addresses of the config file.
//!
//! Nobody can find out which addresses these are: the answers are always the same, and a code is only
//! sent afterwards.

mod codes;
mod mail;

use std::sync::{Arc, Mutex};
use std::time::Instant;

use async_trait::async_trait;
use blcks_authentication::{
    AuthenticationModule, LOGIN, LoginAnswer, LoginError, LoginField, LoginProgress, LoginStep,
    Principal, Role, STATE, Token, parse_address,
};
use blcks_module::{BoxError, Health, HealthStatus, Module, ModuleGroup, ModuleType};
use schemars::{JsonSchema, Schema, SchemaGenerator};
use serde::Serialize;
use tokio::sync::Mutex as AsyncMutex;
use tokio::sync::mpsc::{Receiver, Sender, channel};

use crate::codes::{Codes, MAX_CODES, SESSION_DURATION};
use crate::mail::Mailer;
pub use crate::mail::{Encryption, InvalidSetting, SmtpOptions};

const TYPE: ModuleType = ModuleType::new("email");

const ADDRESS: &str = "address";
const CODE: &str = "code";

/// Null if no mail was sent yet, or if the last one could be sent.
#[derive(Clone, Default, Serialize, JsonSchema)]
#[schemars(rename = "EmailDetails")]
struct Details {
    /// Why the last mail could not be sent.
    error: Option<String>,
}

struct Mail {
    address: String,
    code: String,
}

/// Sessions and codes only exist in memory, so all of them end when the node is stopped, and other nodes
/// do not accept them.
pub struct EmailAuthenticationModule {
    codes: Mutex<Codes>,
    mailer: Mailer,
    outbox: Sender<Mail>,
    /// Only used by `start`.
    to_send: AsyncMutex<Receiver<Mail>>,
    details: Mutex<Details>,
}

impl EmailAuthenticationModule {
    /// Only these addresses can log in. The error never contains a value.
    pub fn new(addresses: &[String], smtp: SmtpOptions) -> Result<Self, InvalidSetting> {
        let addresses = addresses.iter().map(|address| parse_address(address));
        let addresses: Option<Vec<_>> = addresses.collect();
        let addresses = addresses.ok_or(InvalidSetting("addresses", "expected email addresses"))?;
        if addresses.is_empty() {
            return Err(InvalidSetting("addresses", "at least one is needed"));
        }
        // More than this are never waiting, because no more codes are created.
        let (outbox, to_send) = channel(MAX_CODES);
        Ok(Self {
            codes: Mutex::new(Codes::new(addresses)),
            mailer: Mailer::new(smtp)?,
            outbox,
            to_send: AsyncMutex::new(to_send),
            details: Mutex::default(),
        })
    }

    fn request_code(&self, address: &str) -> LoginStep {
        let address = parse_address(address).unwrap_or_default();
        let (state, code) = (self.codes.lock().unwrap()).create(&address, Instant::now());
        if let Some(code) = code {
            // Fails if too many are waiting. Nobody is told, like for unknown addresses.
            let _ = self.outbox.try_send(Mail { address, code });
        }
        LoginStep::Form {
            message: Some(
                "If this address can log in, it gets an email with a code. The code is valid for \
                 15 minutes."
                    .to_string(),
            ),
            fields: vec![LoginField {
                name: CODE.to_string(),
                label: "Code".to_string(),
                secret: false,
            }],
            state: Some(state),
        }
    }
}

#[async_trait]
impl Module for EmailAuthenticationModule {
    fn module_type(&self) -> ModuleType {
        TYPE
    }

    fn group(&self) -> Option<ModuleGroup> {
        Some(LOGIN)
    }

    fn name(&self) -> &'static str {
        "email"
    }

    /// Sends the mails one after the other, so that nobody has to wait for the mail server.
    async fn start(self: Arc<Self>) -> Result<(), BoxError> {
        let mut to_send = self.to_send.lock().await;
        // Never ends, because the sender exists as long as the module.
        while let Some(mail) = to_send.recv().await {
            let error = self.mailer.send(&mail.address, &mail.code).await.err();
            if let Some(error) = &error {
                eprintln!("could not send an email with a code: {error}");
            }
            self.details.lock().unwrap().error = error;
        }
        Ok(())
    }

    /// Only degraded, because there are other ways to log in.
    async fn health(&self) -> Health {
        let details = self.details.lock().unwrap().clone();
        let status = match details.error {
            Some(_) => HealthStatus::Degraded,
            None => HealthStatus::Healthy,
        };
        Health::new(status, details)
    }

    fn details_schema(&self, generator: &mut SchemaGenerator) -> Schema {
        generator.subschema_for::<Details>()
    }
}

#[async_trait]
impl AuthenticationModule for EmailAuthenticationModule {
    async fn begin_login(&self) -> Result<LoginStep, LoginError> {
        Ok(LoginStep::form(vec![LoginField {
            name: ADDRESS.to_string(),
            label: "Email address".to_string(),
            secret: false,
        }]))
    }

    async fn complete_login(&self, answer: LoginAnswer) -> Result<LoginProgress, LoginError> {
        let Some(state) = answer.get(STATE) else {
            let address = answer.get(ADDRESS).ok_or(LoginError::Rejected)?;
            return Ok(LoginProgress::Next(self.request_code(address)));
        };
        let code = answer.get(CODE).ok_or(LoginError::Rejected)?;
        let mut codes = self.codes.lock().unwrap();
        let token = codes.exchange(state, code, Instant::now());
        Ok(LoginProgress::Finished(Token {
            value: token.ok_or(LoginError::Rejected)?,
            expires_in: Some(SESSION_DURATION),
        }))
    }

    async fn authenticate(&self, token: &[u8]) -> Result<Principal, LoginError> {
        let codes = self.codes.lock().unwrap();
        let address = codes.address_of(token, Instant::now());
        Ok(Principal {
            id: address.ok_or(LoginError::Rejected)?,
            role: Role::Admin,
        })
    }
}

#[cfg(test)]
mod tests;
