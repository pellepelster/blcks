//! Allows to log in with a code that is sent by email. The addresses in the admin settings
//! belong to administrators, all others to the users of the cluster.
//!
//! Nobody can find out which addresses these are: the answers are always the same, and a code is only
//! sent afterwards.

mod codes;
mod mail;
mod settings;

use std::collections::{HashMap, HashSet};
use std::net::IpAddr;
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use async_trait::async_trait;
use blcks_authentication::{
    AuthenticationModule, KnownUser, LOGIN, LoginAnswer, LoginError, LoginField, LoginProgress,
    LoginStep, Principal, Role, STATE, Token, UserDirectory, account_id, parse_address,
};
use blcks_base::{hex, time_since_1970};
use blcks_module::{BoxError, Health, HealthStatus, Module, ModuleGroup, ModuleType};
use blcks_module::{EnabledSetting, ModuleSettings, SettingsSource};
use blcks_module_session_authority::{EndedSessions, Session, SessionAuthority};
use blcks_settings::Settings;
use schemars::{JsonSchema, Schema, SchemaGenerator};
use serde::Serialize;
use sha2::{Digest, Sha256};
use tokio::sync::Mutex as AsyncMutex;
use tokio::sync::mpsc::{Receiver, Sender, channel};
use tokio::time::sleep;

use crate::codes::{Codes, MAX_CODES};
use crate::mail::{Mailer, SmtpOptions};
use crate::settings::{
    ENABLED, InvalidSetting, SETTINGS, administrators, problems_of, smtp_options,
};

const TYPE: ModuleType = ModuleType::new("email");

/// How long to wait until the other nodes are told again that a session was ended.
const RETRY_INTERVAL: Duration = Duration::from_millis(if cfg!(test) { 20 } else { 10_000 });

const ADDRESS: &str = "address";
const CODE: &str = "code";

#[derive(Serialize, JsonSchema)]
#[schemars(rename = "EmailDetails")]
struct Details {
    /// Why the last mail could not be sent, or what is wrong with the settings. Null if there is no problem,
    /// or if no mail was sent yet.
    error: Option<String>,
}

/// Why the last mail could not be sent.
struct Problem {
    /// The problem does not matter anymore with other ones.
    options: SmtpOptions,
    error: String,
}

struct Mail {
    address: String,
    code: String,
}

/// Who can log in.
struct Owner {
    address: String,
    /// `None` for an administrator, otherwise made from `KnownUser`.
    sessions: Option<String>,
}

/// Codes only exist in memory, so all of them end when the node is stopped, and other nodes do not accept
/// them. The sessions stay valid.
pub struct EmailAuthenticationModule {
    settings: Box<dyn SettingsSource>,
    /// Without it, only administrators can log in.
    users: Option<Arc<dyn UserDirectory>>,
    codes: Mutex<Codes>,
    sessions: SessionAuthority,
    /// Sessions that were ended on this node, and whether the other nodes know it. So they also end here if
    /// the others can not be told yet.
    ended_here: Mutex<HashMap<String, (Session, bool)>>,
    /// Without it, only this node knows which sessions were ended, and only until it is stopped.
    ended: Option<Arc<dyn EndedSessions>>,
    outbox: Sender<Mail>,
    /// Only used by `start`.
    to_send: AsyncMutex<Receiver<Mail>>,
    problem: Mutex<Option<Problem>>,
}

impl EmailAuthenticationModule {
    pub const TYPE: ModuleType = TYPE;
    pub const ENABLED: &'static EnabledSetting = &ENABLED;

    /// The settings have to be the ones of this module.
    pub fn new(settings: impl SettingsSource, sessions: SessionAuthority) -> Self {
        // More than this are never waiting, because no more codes are created.
        let (outbox, to_send) = channel(MAX_CODES);
        Self {
            settings: Box::new(settings),
            users: None,
            codes: Mutex::default(),
            sessions,
            ended_here: Mutex::default(),
            ended: None,
            outbox,
            to_send: AsyncMutex::new(to_send),
            problem: Mutex::default(),
        }
    }

    /// Also lets these users log in.
    pub fn with_users(mut self, users: Arc<dyn UserDirectory>) -> Self {
        self.users = Some(users);
        self
    }

    /// Ends sessions on all nodes, and also remembers this after a restart.
    pub fn with_ended_sessions(mut self, ended: Arc<dyn EndedSessions>) -> Self {
        self.ended = Some(ended);
        self
    }

    /// `None` if the token is not one of this module, or its session was ended.
    async fn session_of(&self, token: &[u8]) -> Result<Option<Session>, LoginError> {
        let Some(session) = self.sessions.read(TYPE, token) else {
            return Ok(None);
        };
        if self.ended_here.lock().unwrap().contains_key(&session.id) {
            return Ok(None);
        }
        if let Some(ended) = &self.ended {
            let has_ended = ended.contains(&session).await.map_err(|error| {
                eprintln!("could not read the ended sessions: {error}");
                LoginError::Unavailable
            })?;
            if has_ended {
                return Ok(None);
            }
        }
        Ok(Some(session))
    }

    /// Tells the other nodes that a session was ended here.
    async fn record_end(&self, session: &Session) -> Result<(), BoxError> {
        if let Some(ended) = &self.ended {
            ended.add(session).await?;
        }
        if let Some((_, is_known)) = self.ended_here.lock().unwrap().get_mut(&session.id) {
            *is_known = true;
        }
        Ok(())
    }

    /// Tries again what did not work, e.g. because there was no majority. Never ends.
    async fn record_missing_ends(&self) {
        loop {
            sleep(RETRY_INTERVAL).await;
            let missing: Vec<_> = {
                let ended = self.ended_here.lock().unwrap();
                let missing = ended.values().filter(|(_, is_known)| !is_known);
                missing.map(|(session, _)| session.clone()).collect()
            };
            for session in missing {
                if self.record_end(&session).await.is_err() {
                    // The others would not work either.
                    break;
                }
            }
        }
    }

    /// Sends the mails one after the other, so that nobody has to wait for the mail server. Never ends,
    /// because the sender exists as long as the module.
    async fn send_mails(&self) {
        let mut to_send = self.to_send.lock().await;
        while let Some(mail) = to_send.recv().await {
            let options = match self.settings.settings().await {
                Ok(Some(settings)) => smtp_options(&settings),
                // It was turned off since.
                Ok(None) => continue,
                Err(error) => {
                    eprintln!("could not read how to send an email: {error}");
                    continue;
                }
            };
            // Only invalid if two administrators changed them at the same time. The health tells it.
            let Ok(options) = options else { continue };
            let Ok(mailer) = Mailer::new(&options) else {
                continue;
            };
            let error = mailer.send(&mail.address, &mail.code).await.err();
            if let Some(error) = &error {
                eprintln!("could not send an email with a code: {error}");
            }
            *self.problem.lock().unwrap() = error.map(|error| Problem { options, error });
        }
    }

    /// The current ones. Fails for all addresses if it was turned off just now.
    async fn administrators(&self) -> Result<HashSet<String>, LoginError> {
        let settings = self.settings.settings().await.map_err(|error| {
            eprintln!("could not read the administrators: {error}");
            LoginError::Unavailable
        })?;
        let settings = settings.ok_or(LoginError::Rejected)?;
        administrators(&settings).map_err(|InvalidSetting(..)| LoginError::Unavailable)
    }

    async fn error(&self) -> Option<String> {
        let settings = match self.settings.settings().await {
            Ok(settings) => settings?,
            Err(_) => return Some("the settings can not be read".to_string()),
        };
        let problems = problems_of(&settings);
        if !problems.is_empty() {
            return Some(problems.join(" "));
        }
        let options = smtp_options(&settings).ok();
        let problem = self.problem.lock().unwrap();
        let problem = problem.as_ref();
        let problem = problem.filter(|problem| Some(&problem.options) == options.as_ref());
        problem.map(|problem| problem.error.clone())
    }

    async fn find_user(&self, address: &str) -> Result<Option<KnownUser>, LoginError> {
        let Some(users) = &self.users else {
            return Ok(None);
        };
        users.find(address).await.map_err(|error| {
            eprintln!("could not read the users: {error}");
            LoginError::Unavailable
        })
    }

    /// `None` if the address can not log in. Does the same for all addresses, so that the duration and
    /// the errors do not tell which of them are known.
    async fn owner_of(&self, address: String) -> Result<Option<Owner>, LoginError> {
        let administrators = self.administrators().await?;
        let user = self.find_user(&address).await?;
        let sessions = match user {
            _ if administrators.contains(&address) => None,
            Some(user) => Some(fingerprint(&user)),
            None => return Ok(None),
        };
        Ok(Some(Owner { address, sessions }))
    }

    /// Who a session belongs to, if it is still valid.
    async fn principal_of(&self, session: Session) -> Result<Principal, LoginError> {
        let address = session.subject;
        let Some(sessions) = session.started_with else {
            // The settings can have changed since.
            if !self.administrators().await?.contains(&address) {
                return Err(LoginError::Rejected);
            }
            return Ok(Principal {
                id: account_id(&address),
                name: address,
                role: if session.app { Role::User } else { Role::Admin },
                shared: false,
            });
        };
        // Asked for each request, so that it ends on all nodes when the user is deleted or signed out.
        match self.find_user(&address).await? {
            Some(user) if fingerprint(&user) == sessions => Ok(Principal {
                id: user.id,
                name: address,
                role: Role::User,
                shared: false,
            }),
            _ => Err(LoginError::Rejected),
        }
    }

    async fn request_code(&self, client: IpAddr, address: &str) -> Result<LoginStep, LoginError> {
        let address = parse_address(address).unwrap_or_default();
        let known = self.owner_of(address.clone()).await?.is_some();
        let (state, code) =
            (self.codes.lock().unwrap()).create(client, &address, known, Instant::now());
        if let Some(code) = code {
            // Fails if too many are waiting. Nobody is told, like for unknown addresses.
            let _ = self.outbox.try_send(Mail { address, code });
        }
        Ok(LoginStep::Form {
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
        })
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

    async fn start(self: Arc<Self>) -> Result<(), BoxError> {
        tokio::join!(self.send_mails(), self.record_missing_ends());
        Ok(())
    }

    /// Only degraded, because there are other ways to log in.
    async fn health(&self) -> Health {
        let error = self.error().await;
        let status = match error {
            Some(_) => HealthStatus::Degraded,
            None => HealthStatus::Healthy,
        };
        Health::new(status, Details { error })
    }

    fn details_schema(&self, generator: &mut SchemaGenerator) -> Schema {
        generator.subschema_for::<Details>()
    }

    fn admin_settings(&self) -> Option<&'static ModuleSettings> {
        Some(&SETTINGS)
    }

    fn enabled_setting(&self) -> Option<&'static EnabledSetting> {
        Some(&ENABLED)
    }

    fn settings_source(&self) -> Option<&dyn SettingsSource> {
        Some(&*self.settings)
    }

    /// Does not connect to the mail server, because an attempt to log in tells if it works.
    async fn check_settings(&self, _old: &Settings, new: &Settings) -> Vec<String> {
        if ENABLED.is_on(new) {
            problems_of(new)
        } else {
            Vec::new()
        }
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

    async fn complete_login(
        &self,
        client: IpAddr,
        answer: LoginAnswer,
    ) -> Result<LoginProgress, LoginError> {
        let Some(state) = answer.get(STATE) else {
            let address = answer.get(ADDRESS).ok_or(LoginError::Rejected)?;
            return Ok(LoginProgress::Next(
                self.request_code(client, address).await?,
            ));
        };
        let code = answer.get(CODE).ok_or(LoginError::Rejected)?;
        let address = (self.codes.lock().unwrap()).redeem(state, code, Instant::now());
        // Asked again, because the user could be deleted since the code was sent.
        let owner = self.owner_of(address.ok_or(LoginError::Rejected)?).await?;
        let owner = owner.ok_or(LoginError::Rejected)?;
        let token = self.sessions.start(TYPE, owner.address, owner.sessions);
        Ok(LoginProgress::Finished(token))
    }

    async fn authenticate(&self, token: &[u8]) -> Result<Principal, LoginError> {
        let session = self.session_of(token).await?.ok_or(LoginError::Rejected)?;
        self.principal_of(session).await
    }

    async fn start_app_session(&self, token: &[u8]) -> Result<Token, LoginError> {
        let session = self.session_of(token).await?.ok_or(LoginError::Rejected)?;
        self.principal_of(session.clone()).await?;
        // Ends together with the sessions that the user has now.
        let token = self.sessions.start_app(&session);
        token.ok_or(LoginError::Rejected)
    }

    async fn end_session(&self, token: &[u8]) -> Result<(), LoginError> {
        let Some(session) = self.sessions.read(TYPE, token) else {
            return Ok(());
        };
        // Would have to be remembered forever. It ends with the user (SECURITY-1).
        if session.app {
            return Ok(());
        }
        {
            let mut ended = self.ended_here.lock().unwrap();
            let now = time_since_1970().as_secs();
            ended.retain(|_, (session, _)| session.expires_at >= Some(now));
            ended.insert(session.id.clone(), (session.clone(), false));
        }
        self.record_end(&session).await.map_err(|error| {
            eprintln!("could not end a session on all nodes yet: {error}");
            LoginError::Unavailable
        })
    }
}

/// Changes when all sessions of the user are ended. The stored value is never shown, but everybody can read
/// their own token.
fn fingerprint(user: &KnownUser) -> String {
    hex(&Sha256::digest(&user.sessions))
}

#[cfg(test)]
mod tests;
