//! Gets a certificate for the domain of the cluster, and renews it. The certificate is the same on all nodes,
//! and only one node at a time orders one.

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

mod authority;
mod certificate;
mod domain;
mod parameters;
mod state;
#[cfg(test)]
mod tests;
mod texts;

use std::collections::BTreeMap;
use std::sync::{Arc, Mutex};
use std::time::Duration;
use std::{fmt, io};

use async_trait::async_trait;
use blcks_base::time_since_1970;
use blcks_module::{BoxError, Health, HealthStatus, Module, ModuleType};
use blcks_module::{EnabledSetting, ModuleSettings, SettingsSource};
use blcks_module_cluster::RaftClusterModule;
use blcks_problem::{Language, Problem};
use blcks_settings::{Setting, SettingType, Settings};
use rustls::sign::CertifiedKey;
use schemars::{JsonSchema, Schema, SchemaGenerator};
use serde::Serialize;
use time::OffsetDateTime;
use time::format_description::well_known::Rfc3339;
use tokio::sync::watch;
use tokio::time::{sleep, timeout};
use uuid::Uuid;

use self::authority::{AcmeClient, Authority, Issued, OrderError};
use self::certificate::Certificate;
use self::domain::problem_of_domain;
pub use self::parameters::AcmeParameters;
use self::state::{Account, State, Stored};

static ENABLED: EnabledSetting = EnabledSetting::new(
    "Use HTTPS",
    "While this is on, the cluster gets a certificate for the domain. Everybody who reaches a node can then open \
     the web apps and the API at the ports 80 and 443.",
    false,
);
static DOMAIN: Setting = Setting::new(
    "domain",
    "Domain",
    "For example blcks.example.org. It has to lead to the nodes of this cluster.",
    text(253),
);
static EMAIL: Setting = Setting::new(
    "email",
    "Email address",
    "Optional, for the account at Let's Encrypt.",
    text(254),
);
static TERMS: Setting = Setting::new(
    "accept-terms",
    "I accept the terms of Let's Encrypt",
    "They are at letsencrypt.org/repository.",
    SettingType::Switch { default: false },
);
static TEST_SERVER: Setting = Setting::new(
    "test-server",
    "Use the test server",
    "Browsers do not trust its certificates. It is for a first attempt, because Let's Encrypt limits how many \
     attempts can fail.",
    SettingType::Switch { default: false },
);
static SETTINGS: ModuleSettings = ModuleSettings {
    description: "Get a certificate from Let's Encrypt, and offer the web apps and the API with HTTPS.",
    settings: &[&DOMAIN, &EMAIL, &TERMS, &TEST_SERVER],
};

const fn text(max_length: usize) -> SettingType {
    SettingType::Text {
        default: "",
        max_length,
        secret: false,
    }
}

/// How often the settings and the certificate are checked.
const INTERVAL: Duration = Duration::from_secs(5);
/// How long an order can take. Another node takes over after `RESERVATION`.
const ORDER_TIMEOUT: Duration = Duration::from_secs(5 * 60);
const RESERVATION: u64 = 10 * 60;
/// How often the server is asked when it wants the certificate to be renewed.
const RENEWAL_CHECK: u64 = 6 * 60 * 60;
const RENEWAL_CHECK_TIMEOUT: Duration = Duration::from_secs(30);

/// Which certificate the cluster needs.
#[derive(Clone, Debug, PartialEq, Eq)]
struct Wanted {
    domain: String,
    /// The URL of the directory of the server.
    server: String,
    email: String,
}

/// What a node offers to the network now.
#[derive(Clone, Default)]
pub struct Offer {
    /// `None` while the module is turned off. Then no port is open.
    pub domain: Option<String>,
    pub certificate: Option<Arc<CertifiedKey>>,
    /// Whether browsers accept the certificate, so they can be told to always use HTTPS.
    pub is_trusted: bool,
}

/// Without the key.
impl fmt::Debug for Offer {
    fn fmt(&self, formatter: &mut fmt::Formatter<'_>) -> fmt::Result {
        let mut formatter = formatter.debug_struct("Offer");
        formatter
            .field("domain", &self.domain)
            .finish_non_exhaustive()
    }
}

/// When the server wants a certificate to be renewed.
struct Renewal {
    /// Identifies the certificate.
    chain: String,
    /// `None` if the server does not tell it.
    at: Option<u64>,
    checked_at: u64,
}

pub struct AcmeModule {
    settings: Box<dyn SettingsSource>,
    state: State,
    authority: Box<dyn Authority>,
    server: Option<String>,
    /// Different for each start of each node.
    id: String,
    offer: watch::Sender<Offer>,
    /// The last one that was read, so that it is not parsed each time.
    certificate: Mutex<Option<Arc<Certificate>>>,
    renewal: Mutex<Option<Renewal>>,
    /// A new certificate that could not be stored yet, e.g. because there was no majority. Only in memory.
    unsaved: Mutex<Option<Stored>>,
    /// Why a port of this node can not be used.
    port_problems: Mutex<BTreeMap<u16, String>>,
}

/// Never has the private key.
#[derive(Default, Serialize, JsonSchema)]
struct AcmeDetails {
    domain: Option<String>,
    /// Null if there is no certificate yet, otherwise e.g. `2026-01-31T12:00:00Z`.
    valid_until: Option<String>,
    renewed_at: Option<String>,
    /// Why there is no new certificate, or why a port can not be used.
    error: Option<String>,
}

impl AcmeModule {
    pub const TYPE: ModuleType = ModuleType::new("acme");
    pub const ENABLED: &'static EnabledSetting = &ENABLED;
    pub const SETTINGS: &'static ModuleSettings = &SETTINGS;

    /// The settings have to be the ones of this module.
    pub fn new(
        cluster: &RaftClusterModule,
        settings: impl SettingsSource,
        AcmeParameters { server }: AcmeParameters,
    ) -> Result<Self, BoxError> {
        let url = server.as_ref().map(|server| server.url().to_string());
        let authority = AcmeClient::new(server)?;
        Ok(Self::with_authority(cluster, settings, url, authority))
    }

    fn with_authority(
        cluster: &RaftClusterModule,
        settings: impl SettingsSource,
        server: Option<String>,
        authority: impl Authority,
    ) -> Self {
        Self {
            settings: Box::new(settings),
            state: State::new(cluster, Self::TYPE),
            authority: Box::new(authority),
            server,
            id: Uuid::new_v4().simple().to_string(),
            offer: watch::Sender::default(),
            certificate: Mutex::default(),
            renewal: Mutex::default(),
            unsaved: Mutex::default(),
            port_problems: Mutex::default(),
        }
    }

    /// Changes when the module is turned on or off, and with each new certificate.
    pub fn offer(&self) -> watch::Receiver<Offer> {
        self.offer.subscribe()
    }

    /// What proves to the server that the domain leads to this cluster. `None` if nobody asked for this token.
    pub async fn proof(&self, token: &str) -> Option<String> {
        self.offer.borrow().domain.as_ref()?;
        self.state.proof(token).await.ok()?
    }

    /// Shown in the health. `None` if the port works.
    pub fn report_port(&self, port: u16, problem: Option<String>) {
        let mut problems = self.port_problems.lock().unwrap();
        match problem {
            Some(problem) => problems.insert(port, problem),
            None => problems.remove(&port),
        };
    }

    fn wanted(&self, settings: &Settings) -> Wanted {
        let server = self
            .server
            .clone()
            .unwrap_or_else(|| authority::lets_encrypt(settings.switch(&TEST_SERVER)).to_string());
        Wanted {
            domain: settings.text(&DOMAIN).to_lowercase(),
            server,
            email: settings.text(&EMAIL),
        }
    }

    /// The certificate of the cluster, if it is the wanted one and still valid. `None` if it is damaged, so
    /// that it is replaced.
    async fn current(&self, wanted: &Wanted, now: u64) -> io::Result<Option<Arc<Certificate>>> {
        let Some(stored) = self.state.certificate().await? else {
            return Ok(None);
        };
        let mut last = self.certificate.lock().unwrap();
        let certificate = match &*last {
            Some(last) if last.stored == stored => last.clone(),
            _ => {
                let Ok(certificate) = Certificate::parse(stored) else {
                    return Ok(None);
                };
                let certificate = Arc::new(certificate);
                *last = Some(certificate.clone());
                certificate
            }
        };
        let is_wanted = certificate.stored.domain == wanted.domain
            && certificate.stored.server == wanted.server
            && now < certificate.expires_at;
        Ok(is_wanted.then_some(certificate))
    }

    /// Offers the certificate, and orders a new one if it is time for it. Can be cancelled.
    async fn step(&self, now: u64) -> Result<(), BoxError> {
        let Some(settings) = self.settings.settings().await? else {
            self.publish(None, None);
            return Ok(());
        };
        let wanted = self.wanted(&settings);
        if problem_of_domain(&wanted.domain).is_some() || !settings.switch(&TERMS) {
            // Possible if two administrators change the settings at the same time. The health tells it.
            self.publish(None, None);
            return Ok(());
        }
        let current = self.current(&wanted, now).await?;
        self.publish(Some(&wanted), current.as_deref());
        if let Some(certificate) = current {
            self.check_renewal(&certificate, &wanted, now).await;
            if now < self.renewed_at(&certificate) {
                // Another node got one since.
                self.unsaved.lock().unwrap().take();
                return Ok(());
            }
        }
        // Not ordered again, because the server limits how many there can be.
        let unsaved = self.unsaved.lock().unwrap().clone();
        let unsaved = unsaved
            .filter(|stored| stored.domain == wanted.domain && stored.server == wanted.server);
        if let Some(stored) = unsaved {
            return self.save(stored, &wanted, now).await;
        }
        if !self
            .state
            .reserve(&self.id, &wanted, now, RESERVATION)
            .await?
        {
            return Ok(());
        }
        let result = timeout(ORDER_TIMEOUT, self.order(&wanted)).await;
        let result = result.unwrap_or_else(|_| Err("it took too long".into()));
        // They are of no use anymore.
        if let Err(error) = self.state.delete_proofs().await {
            eprintln!("could not delete the proofs of a domain: {error}");
        }
        match result {
            Ok(stored) => {
                *self.unsaved.lock().unwrap() = Some(stored.clone());
                self.save(stored, &wanted, now).await?;
            }
            Err(error) => {
                eprintln!("could not get a certificate for {}: {error}", wanted.domain);
                self.state.fail(&self.id, error.to_string(), now).await?;
            }
        }
        Ok(())
    }

    /// Gives a new certificate to all nodes.
    async fn save(&self, stored: Stored, wanted: &Wanted, now: u64) -> Result<(), BoxError> {
        self.state.set_certificate(&stored).await?;
        self.unsaved.lock().unwrap().take();
        let pause = Certificate::parse(stored)?.pause;
        self.state.finish(&self.id, now + pause).await?;
        println!("got a certificate for {}", wanted.domain);
        let certificate = self.current(wanted, now).await?;
        self.publish(Some(wanted), certificate.as_deref());
        Ok(())
    }

    async fn order(&self, wanted: &Wanted) -> Result<Stored, BoxError> {
        self.state.delete_proofs().await?;
        let account = self
            .state
            .account()
            .await?
            .filter(|account| account.server == wanted.server && account.email == wanted.email);
        let is_new = account.is_none();
        let account = match account {
            Some(account) => account,
            None => self.create_account(wanted).await?,
        };
        let mut issued = self.order_with(&account, wanted).await;
        if let Err(OrderError::Account(error)) = &issued
            && !is_new
        {
            eprintln!("a new account for certificates is needed: {error}");
            let account = self.create_account(wanted).await?;
            issued = self.order_with(&account, wanted).await;
        }
        let issued = issued.map_err(|error| match error {
            OrderError::Account(error) | OrderError::Failed(error) => error,
        })?;
        let stored = Stored {
            domain: wanted.domain.clone(),
            server: wanted.server.clone(),
            chain: issued.chain,
            private_key: issued.private_key,
        };
        // A certificate that can not be used must not replace the last one.
        Certificate::parse(stored.clone())?;
        Ok(stored)
    }

    async fn create_account(&self, wanted: &Wanted) -> Result<Account, BoxError> {
        let account = Account {
            server: wanted.server.clone(),
            email: wanted.email.clone(),
            credentials: self.authority.create_account(wanted).await?,
        };
        // Also used again if the order fails, because the number of accounts is limited.
        self.state.set_account(&account).await?;
        Ok(account)
    }

    async fn order_with(&self, account: &Account, wanted: &Wanted) -> Result<Issued, OrderError> {
        let order = (self.authority).order(&account.credentials, &wanted.domain, &self.state);
        order.await
    }

    /// The certificate is renewed anyway if this fails.
    async fn check_renewal(&self, certificate: &Certificate, wanted: &Wanted, now: u64) {
        let chain = &certificate.stored.chain;
        let is_known =
            |renewal: &Renewal| renewal.chain == *chain && now < renewal.checked_at + RENEWAL_CHECK;
        if self.renewal.lock().unwrap().as_ref().is_some_and(is_known) {
            return;
        }
        let at = match self.state.account().await {
            Ok(Some(account)) if account.server == wanted.server => {
                let renewal = self.authority.renewal(&account.credentials, chain);
                timeout(RENEWAL_CHECK_TIMEOUT, renewal).await.ok().flatten()
            }
            _ => None,
        };
        *self.renewal.lock().unwrap() = Some(Renewal {
            chain: chain.clone(),
            at,
            checked_at: now,
        });
    }

    fn renewed_at(&self, certificate: &Certificate) -> u64 {
        let renewal = self.renewal.lock().unwrap();
        let renewal =
            (renewal.as_ref()).filter(|renewal| renewal.chain == certificate.stored.chain);
        let at = renewal.and_then(|renewal| renewal.at);
        // Never so late that a failure could not be corrected.
        at.map_or(certificate.renewed_at, |at| {
            at.min(certificate.latest_renewal)
        })
    }

    fn publish(&self, wanted: Option<&Wanted>, certificate: Option<&Certificate>) {
        let is_trusted = |wanted: &Wanted| wanted.server == authority::lets_encrypt(false);
        let new = Offer {
            domain: wanted.map(|wanted| wanted.domain.clone()),
            certificate: certificate.map(|certificate| certificate.key.clone()),
            is_trusted: certificate.is_some() && wanted.is_some_and(is_trusted),
        };
        self.offer.send_if_modified(|offer| {
            let is_same = match (&offer.certificate, &new.certificate) {
                (Some(old), Some(new)) => Arc::ptr_eq(old, new),
                (old, new) => old.is_none() && new.is_none(),
            };
            let changed = !is_same || offer.domain != new.domain;
            *offer = new;
            changed
        });
    }
}

#[async_trait]
impl Module for AcmeModule {
    fn module_type(&self) -> ModuleType {
        Self::TYPE
    }

    fn name(&self) -> &'static str {
        "HTTPS"
    }

    async fn start(self: Arc<Self>) -> Result<(), BoxError> {
        loop {
            if let Err(error) = self.step(now()).await {
                // Tried again soon, e.g. because there is no majority.
                eprintln!("could not check the certificate: {error}");
            }
            sleep(INTERVAL).await;
        }
    }

    /// Only degraded, because everything still works at the address of the API.
    async fn health(&self) -> Health {
        match self.details(now()).await {
            Ok(details) if details.error.is_none() && details.valid_until.is_some() => {
                Health::new(HealthStatus::Healthy, details)
            }
            Ok(details) => Health::new(HealthStatus::Degraded, details),
            Err(error) => {
                let details = AcmeDetails {
                    error: Some(format!("could not read the certificate: {error}")),
                    ..AcmeDetails::default()
                };
                Health::new(HealthStatus::Degraded, details)
            }
        }
    }

    fn details_schema(&self, generator: &mut SchemaGenerator) -> Schema {
        generator.subschema_for::<AcmeDetails>()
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

    async fn check_settings(&self, _old: &Settings, new: &Settings) -> Vec<Problem> {
        problems_of(new)
    }
}

impl AcmeModule {
    async fn details(&self, now: u64) -> Result<AcmeDetails, BoxError> {
        let Some(settings) = self.settings.settings().await? else {
            // It was turned off just now.
            return Ok(AcmeDetails::default());
        };
        let wanted = self.wanted(&settings);
        let certificate = self.current(&wanted, now).await?;
        let ports = self
            .port_problems
            .lock()
            .unwrap()
            .values()
            .cloned()
            .collect();
        let mut problems: Vec<String> = ports;
        problems.extend(self.state.failure(&wanted).await?);
        let settings = problems_of(&settings);
        problems.extend(
            settings
                .iter()
                .map(|problem| problem.message(Language::English)),
        );
        Ok(AcmeDetails {
            domain: Some(wanted.domain),
            valid_until: (certificate.as_ref()).map(|certificate| to_text(certificate.expires_at)),
            renewed_at: (certificate.as_ref())
                .map(|certificate| to_text(self.renewed_at(certificate))),
            error: (!problems.is_empty()).then(|| problems.join(" ")),
        })
    }
}

/// What is missing before the module can be used.
fn problems_of(settings: &Settings) -> Vec<Problem> {
    if !ENABLED.is_on(settings) {
        return Vec::new();
    }
    let mut problems = Vec::new();
    if let Some(problem) = problem_of_domain(&settings.text(&DOMAIN).to_lowercase()) {
        problems.push(problem.into());
    }
    if !settings.switch(&TERMS) {
        problems.push((&texts::TERMS_NOT_ACCEPTED).into());
    }
    let email = settings.text(&EMAIL);
    if !email.is_empty() && (!email.contains('@') || email.contains(char::is_whitespace)) {
        problems.push((&texts::INVALID_EMAIL).into());
    }
    problems
}

/// In seconds since 1970.
fn now() -> u64 {
    time_since_1970().as_secs()
}

fn to_text(time: u64) -> String {
    let time = i64::try_from(time).ok();
    let time = time.and_then(|time| OffsetDateTime::from_unix_timestamp(time).ok());
    let text = time.and_then(|time| time.format(&Rfc3339).ok());
    text.unwrap_or_else(|| "never".to_string())
}
