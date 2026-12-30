//! Allows to log in with a code that is sent by email. The addresses in the admin settings
//! belong to administrators, all others to the users of the cluster.
//!
//! Nobody can find out which addresses these are: the answers are always the same, and a code is only
//! sent afterwards.

mod codes;
mod settings;
mod texts;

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
use blcks_module_mail::{MailError, MailSender};
use blcks_module_session_authority::{EndedSessions, Session, SessionAuthority};
use blcks_problem::{Kind, Language, Problem};
use blcks_settings::{SettingChanges, Settings};
use schemars::{JsonSchema, Schema, SchemaGenerator};
use serde::Serialize;
use sha2::{Digest, Sha256};
use tokio::sync::Mutex as AsyncMutex;
use tokio::sync::mpsc::{Receiver, Sender, channel};
use tokio::time::sleep;

use crate::codes::{Codes, MAX_CODES};
use crate::settings::{ENABLED, MOVED, SETTINGS, administrators};

const TYPE: ModuleType = ModuleType::new("email");

/// How long to wait until the other nodes are told again that a session was ended.
const RETRY_INTERVAL: Duration = Duration::from_millis(if cfg!(test) { 20 } else { 10_000 });

const SUBJECT: &str = "Your code for solidblocks";

const ADDRESS: &str = "address";
const CODE: &str = "code";

#[derive(Serialize, JsonSchema)]
#[schemars(rename = "EmailDetails")]
struct Details {
    /// Why nobody can get a code now, null if there is no problem. The health of the mail server tells if the
    /// last email could not be sent.
    error: Option<String>,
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
    mail: Arc<dyn MailSender>,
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
}

impl EmailAuthenticationModule {
    pub const TYPE: ModuleType = TYPE;
    pub const ENABLED: &'static EnabledSetting = &ENABLED;

    /// The settings have to be the ones of this module.
    pub fn new(
        settings: impl SettingsSource,
        mail: Arc<dyn MailSender>,
        sessions: SessionAuthority,
    ) -> Self {
        // More than this are never waiting, because no more codes are created.
        let (outbox, to_send) = channel(MAX_CODES);
        Self {
            settings: Box::new(settings),
            mail,
            users: None,
            codes: Mutex::default(),
            sessions,
            ended_here: Mutex::default(),
            ended: None,
            outbox,
            to_send: AsyncMutex::new(to_send),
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
            // Not if it was turned off since.
            if !matches!(self.settings.is_on().await, Ok(true)) {
                continue;
            }
            let Mail { address, code } = mail;
            let text = format!(
                "Your code to log in is:\n\n{code}\n\nIt is valid for 15 minutes, and can only be used \
                 once. If you did not ask for it, ignore this email, and do not tell anybody the \
                 code.\n"
            );
            if let Err(error) = self.mail.send(&address, SUBJECT, &text).await {
                eprintln!("could not send an email with a code: {error}");
            }
        }
    }

    async fn check_mail(&self) -> Result<(), LoginError> {
        let ready = self.mail.check_ready().await;
        ready.map_err(|_| LoginError::Unavailable)
    }

    /// The current ones. Fails for all addresses if it was turned off just now.
    async fn administrators(&self) -> Result<HashSet<String>, LoginError> {
        let settings = self.settings.settings().await.map_err(|error| {
            eprintln!("could not read the administrators: {error}");
            LoginError::Unavailable
        })?;
        let settings = settings.ok_or(LoginError::Rejected)?;
        administrators(&settings).map_err(|_| LoginError::Unavailable)
    }

    async fn error(&self) -> Option<String> {
        let settings = match self.settings.settings().await {
            Ok(settings) => settings?,
            Err(_) => return Some("the settings can not be read".to_string()),
        };
        let problem = administrators(&settings).err();
        match problem {
            Some(problem) => Some(problem.in_language(Language::English).to_string()),
            None => (self.mail.check_ready().await.err()).map(|error| error.to_string()),
        }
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
        // The same for all addresses.
        self.check_mail().await?;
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

    /// Removes what older versions stored here.
    fn complete_changes(&self, _old: &Settings, changes: &mut SettingChanges) {
        changes.extend(MOVED.map(|name| (name, None)));
    }

    /// Does not connect to the mail server, because an attempt to log in tells if it works.
    async fn check_settings(&self, old: &Settings, new: &Settings) -> Vec<Problem> {
        if !ENABLED.is_on(new) {
            return Vec::new();
        }
        let problem = administrators(new).err().map(Problem::from);
        let mut problems = Vec::from_iter(problem);
        // Not needed for other changes, so that an administrator can still be removed.
        if !ENABLED.is_on(old) {
            let text = match self.mail.check_ready().await {
                Ok(()) => return problems,
                Err(MailError::Off) => &texts::MAIL_SERVER_OFF,
                Err(_) => &texts::MAIL_SERVER_NOT_READY,
            };
            problems.push(Problem::from(text).of_kind(Kind::Conflict));
        }
        problems
    }
}

#[async_trait]
impl AuthenticationModule for EmailAuthenticationModule {
    async fn begin_login(&self) -> Result<LoginStep, LoginError> {
        self.check_mail().await?;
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
