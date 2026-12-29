//! Talks to the server that issues the certificates.

use std::path::Path;
use std::sync::Arc;
use std::time::Duration;

use async_trait::async_trait;
use blcks_module::BoxError;
use hyper_util::client::legacy::Client;
use hyper_util::rt::TokioExecutor;
use instant_acme::{
    Account, AccountCredentials, AuthorizationStatus, CertificateIdentifier, ChallengeType, Error,
    HttpClient, Identifier, LetsEncrypt, NewAccount, NewOrder, Order, OrderStatus, RetryPolicy,
};
use rustls::crypto::ring;
use rustls::pki_types::CertificateDer;
use rustls::pki_types::pem::PemObject;
use rustls::{ClientConfig, RootCertStore};
use tokio::time::sleep;

use crate::Wanted;

/// So that all nodes know a proof before the server asks for it.
const REPLICATION_TIME: Duration = Duration::from_secs(if cfg!(test) { 0 } else { 2 });
const RETRIES: RetryPolicy = RetryPolicy::new()
    .initial_delay(Duration::from_secs(1))
    .backoff(1.5)
    .timeout(Duration::from_secs(120));

/// Lets the nodes answer the server when it checks who the domain belongs to.
#[async_trait]
pub(crate) trait Proofs: Send + Sync {
    async fn publish(&self, token: &str, proof: &str) -> Result<(), BoxError>;
}

pub(crate) struct Issued {
    pub(crate) chain: String,
    pub(crate) private_key: String,
}

/// A server that issues certificates. The errors are shown to administrators, so they contain no secrets.
#[async_trait]
pub(crate) trait Authority: Send + Sync + 'static {
    /// Returns its credentials, which are secret.
    async fn create_account(&self, wanted: &Wanted) -> Result<String, BoxError>;

    async fn order(
        &self,
        credentials: &str,
        domain: &str,
        proofs: &dyn Proofs,
    ) -> Result<Issued, BoxError>;

    /// When the server wants the certificate to be renewed, in seconds since 1970. `None` if it does not tell
    /// it.
    async fn renewal(&self, credentials: &str, chain: &str) -> Option<u64>;
}

/// Replaces Let's Encrypt, e.g. for an own network or for tests.
pub struct AcmeServer {
    url: String,
    /// The only certificate it is trusted with.
    root: CertificateDer<'static>,
}

#[derive(Debug, thiserror::Error)]
#[error("{0}")]
pub struct InvalidServer(String);

impl AcmeServer {
    /// `root` is a file in the PEM format.
    pub fn new(url: String, root: &Path) -> Result<Self, InvalidServer> {
        if !url.starts_with("https://") {
            return Err(InvalidServer(
                "the URL has to start with https://".to_string(),
            ));
        }
        let root = CertificateDer::from_pem_file(root).map_err(|error| {
            InvalidServer(format!("could not read {}: {error}", root.display()))
        })?;
        Ok(Self { url, root })
    }

    pub(crate) fn url(&self) -> &str {
        &self.url
    }
}

pub(crate) fn lets_encrypt(test_server: bool) -> &'static str {
    if test_server {
        LetsEncrypt::Staging.url()
    } else {
        LetsEncrypt::Production.url()
    }
}

/// With the protocol ACME (RFC 8555).
pub(crate) struct AcmeClient(ClientConfig);

impl AcmeClient {
    pub(crate) fn new(server: Option<AcmeServer>) -> Result<Self, InvalidServer> {
        let mut roots = RootCertStore::empty();
        match server {
            Some(server) => roots
                .add(server.root)
                .map_err(|error| InvalidServer(format!("the certificate is wrong: {error}")))?,
            None => roots.extend(webpki_roots::TLS_SERVER_ROOTS.iter().cloned()),
        }
        // The same as for all other connections, so that the program contains only one.
        #[allow(deprecated)]
        let provider = Arc::new(ring::default_provider());
        let config = ClientConfig::builder_with_provider(provider)
            .with_safe_default_protocol_versions()
            .map_err(|error| InvalidServer(error.to_string()))?;
        let config = config.with_root_certificates(roots).with_no_client_auth();
        Ok(Self(config))
    }

    fn client(&self) -> Box<dyn HttpClient> {
        let connector = hyper_rustls::HttpsConnectorBuilder::new()
            .with_tls_config(self.0.clone())
            .https_only()
            .enable_http1()
            .build();
        Box::new(Client::builder(TokioExecutor::new()).build::<_, _>(connector))
    }

    async fn account(&self, credentials: &str) -> Result<Account, BoxError> {
        let credentials: AccountCredentials =
            serde_json::from_str(credentials).map_err(|_| "the stored account is damaged")?;
        let builder = Account::builder_with_http(self.client());
        Ok(builder.from_credentials(credentials).await?)
    }
}

#[async_trait]
impl Authority for AcmeClient {
    async fn create_account(&self, wanted: &Wanted) -> Result<String, BoxError> {
        let contact = format!("mailto:{}", wanted.email);
        let contact = [contact.as_str()];
        let new = NewAccount {
            contact: if wanted.email.is_empty() {
                &[]
            } else {
                &contact
            },
            // The module does nothing before they are accepted in its settings.
            terms_of_service_agreed: true,
            only_return_existing: false,
        };
        let builder = Account::builder_with_http(self.client());
        let (_, credentials) = builder.create(&new, wanted.server.clone(), None).await?;
        Ok(serde_json::to_string(&credentials)?)
    }

    async fn order(
        &self,
        credentials: &str,
        domain: &str,
        proofs: &dyn Proofs,
    ) -> Result<Issued, BoxError> {
        let account = self.account(credentials).await?;
        let domains = [Identifier::Dns(domain.to_string())];
        let mut order = account.new_order(&NewOrder::new(&domains)).await?;
        let mut authorizations = order.authorizations();
        while let Some(authorization) = authorizations.next().await {
            let mut authorization = authorization?;
            if authorization.status == AuthorizationStatus::Valid {
                continue;
            }
            let mut challenge = (authorization.challenge(ChallengeType::Http01))
                .ok_or("the server does not offer to check the domain with HTTP")?;
            let proof = challenge.key_authorization();
            proofs.publish(&challenge.token, proof.as_str()).await?;
            sleep(REPLICATION_TIME).await;
            challenge.set_ready().await?;
        }
        let not_ready: BoxError = match order.poll_ready(&RETRIES).await {
            Ok(OrderStatus::Ready) => return finish(order).await,
            Ok(_) => "the server did not accept the order".into(),
            // Some servers also tell the problem of the domain as an error of the order.
            Err(error @ Error::Api(_)) => error.into(),
            Err(error) => return Err(error.into()),
        };
        let problem = problem_of(&mut order).await;
        Err(problem.map_or(not_ready, Into::into))
    }

    async fn renewal(&self, credentials: &str, chain: &str) -> Option<u64> {
        let certificate = CertificateDer::from_pem_slice(chain.as_bytes()).ok()?;
        let id = CertificateIdentifier::try_from(&certificate).ok()?;
        let account = self.account(credentials).await.ok()?;
        let (renewal, _) = account.renewal_info(&id).await.ok()?;
        renewal
            .suggested_window
            .start
            .unix_timestamp()
            .try_into()
            .ok()
    }
}

/// Gets the certificate after the server has accepted the domain.
async fn finish(mut order: Order) -> Result<Issued, BoxError> {
    let private_key = order.finalize().await?;
    let chain = order.poll_certificate(&RETRIES).await?;
    Ok(Issued { chain, private_key })
}

/// Why the server does not accept the domain. `None` if the domain is not the problem.
async fn problem_of(order: &mut Order) -> Option<String> {
    let mut authorizations = order.authorizations();
    while let Some(Ok(mut authorization)) = authorizations.next().await {
        let Ok(state) = authorization.refresh().await else {
            continue;
        };
        let problem = state
            .challenges
            .iter()
            .find_map(|challenge| challenge.error.as_ref());
        if let Some(problem) = problem {
            return Some(format!("the check of the domain failed: {problem}"));
        }
    }
    None
}
