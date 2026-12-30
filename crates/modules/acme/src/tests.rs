use std::sync::atomic::{AtomicUsize, Ordering};
use std::time::Duration;

use blcks_module::ModuleId;
use blcks_module_cluster::testing;
use blcks_module_settings::SettingsModule;
use blcks_raft::KeyValueStore;
use rcgen::{CertificateParams, KeyPair, date_time_ymd};
use serde_json::json;
use tempfile::TempDir;

use super::authority::{Issued, Proofs};
use super::*;

const DAY: u64 = 24 * 60 * 60;
/// 2026-01-01, when all certificates begin to be valid.
const START: u64 = 1_767_225_600;
/// They are valid for 90 days.
const RENEWAL: u64 = START + 60 * DAY;

/// Counts what it is asked for.
#[derive(Default)]
struct TestAuthority {
    accounts: AtomicUsize,
    orders: AtomicUsize,
    /// How many of the first accounts the server does not know anymore.
    forgotten: AtomicUsize,
    fails: Mutex<bool>,
    hangs: Mutex<bool>,
    renewal: Mutex<Option<u64>>,
}

#[async_trait]
impl Authority for Arc<TestAuthority> {
    async fn create_account(&self, _: &Wanted) -> Result<String, BoxError> {
        let number = self.accounts.fetch_add(1, Ordering::Relaxed);
        Ok(format!("secret-account-{number}"))
    }

    async fn order(
        &self,
        credentials: &str,
        domain: &str,
        proofs: &dyn Proofs,
    ) -> Result<Issued, OrderError> {
        let number = credentials.strip_prefix("secret-account-").unwrap();
        if number.parse::<usize>().unwrap() < self.forgotten.load(Ordering::Relaxed) {
            return Err(OrderError::Account("the account does not exist".into()));
        }
        self.orders.fetch_add(1, Ordering::Relaxed);
        proofs.publish("token", "proof").await?;
        if *self.hangs.lock().unwrap() {
            std::future::pending::<()>().await;
        }
        if *self.fails.lock().unwrap() {
            return Err("the domain is wrong".into());
        }
        Ok(issue(domain))
    }

    async fn renewal(&self, _: &str, _: &str) -> Option<u64> {
        *self.renewal.lock().unwrap()
    }
}

fn issue(domain: &str) -> Issued {
    let key = KeyPair::generate().unwrap();
    let mut params = CertificateParams::new([domain.to_string()]).unwrap();
    params.not_before = date_time_ymd(2026, 1, 1);
    params.not_after = date_time_ymd(2026, 4, 1);
    Issued {
        chain: params.self_signed(&key).unwrap().pem(),
        private_key: key.serialize_pem(),
    }
}

struct Setup {
    _directory: TempDir,
    cluster: RaftClusterModule,
    pairs: KeyValueStore,
    authority: Arc<TestAuthority>,
}

impl Setup {
    async fn start() -> Self {
        let directory = TempDir::new().unwrap();
        let (cluster, pairs) = testing::start(directory.path()).await;
        let setup = Self {
            _directory: directory,
            cluster,
            pairs,
            authority: Arc::default(),
        };
        setup.set("A.example.org", true).await;
        setup.enable(true).await;
        setup
    }

    /// One more node, as far as the module can tell.
    fn module(&self) -> AcmeModule {
        let settings = SettingsModule::new(&self.cluster);
        let settings = settings.of(
            AcmeModule::TYPE,
            ModuleId::DEFAULT,
            Some(AcmeModule::ENABLED),
        );
        AcmeModule::with_authority(&self.cluster, settings, None, self.authority.clone())
    }

    async fn set(&self, domain: &str, accept_terms: bool) {
        let settings = json!({"domain": domain, "accept-terms": accept_terms});
        let key = "modules/acme/default/configuration".to_string();
        self.pairs.set(key, settings.to_string()).await.unwrap();
    }

    async fn enable(&self, enabled: bool) {
        let key = "modules/acme/default/enabled".to_string();
        self.pairs.set(key, enabled.to_string()).await.unwrap();
    }

    fn orders(&self) -> usize {
        self.authority.orders.load(Ordering::Relaxed)
    }
}

fn certificate_of(module: &AcmeModule) -> Option<Arc<CertifiedKey>> {
    module.offer().borrow().certificate.clone()
}

#[tokio::test]
async fn module_8_does_nothing_while_it_is_off() {
    let setup = Setup::start().await;
    setup.enable(false).await;
    let module = setup.module();
    module.step(START).await.unwrap();
    assert_eq!(setup.orders(), 0);
    assert_eq!(module.offer().borrow().domain, None);

    setup.enable(true).await;
    module.step(START).await.unwrap();
    assert!(certificate_of(&module).is_some());
    setup.enable(false).await;
    module.step(START).await.unwrap();
    assert!(certificate_of(&module).is_none());
    assert_eq!(module.offer().borrow().domain, None);
    // It is used again.
    setup.enable(true).await;
    module.step(START).await.unwrap();
    assert!(certificate_of(&module).is_some());
    assert_eq!(setup.orders(), 1);
}

#[tokio::test]
async fn needs_accepted_terms_and_a_domain() {
    let setup = Setup::start().await;
    let module = setup.module();
    setup.set("a.example.org", false).await;
    module.step(START).await.unwrap();
    setup.set("localhost", true).await;
    module.step(START).await.unwrap();
    assert_eq!(setup.orders(), 0);
    let error = module.details(START).await.unwrap().error.unwrap();
    assert!(error.starts_with("The domain "), "{error}");
}

#[tokio::test]
async fn all_nodes_use_the_certificate_that_one_orders() {
    let setup = Setup::start().await;
    let modules = [setup.module(), setup.module(), setup.module()];
    let [first, second, third] = &modules;
    let steps = tokio::join!(first.step(START), second.step(START), third.step(START));
    steps.0.unwrap();
    steps.1.unwrap();
    steps.2.unwrap();
    assert_eq!(setup.orders(), 1);

    let mut certificates = Vec::new();
    for module in &modules {
        module.step(START).await.unwrap();
        certificates.push(certificate_of(module).unwrap().cert.clone());
        let details = module.details(START).await.unwrap();
        assert_eq!(details.domain.unwrap(), "a.example.org");
        assert_eq!(details.valid_until.unwrap(), "2026-04-01T00:00:00Z");
        assert_eq!(details.renewed_at.unwrap(), "2026-03-02T00:00:00Z");
        assert_eq!(details.error, None);
    }
    assert!(certificates.iter().all(|other| *other == certificates[0]));
    assert_eq!(setup.orders(), 1);
}

#[tokio::test]
async fn data_5_everything_is_below_the_key_of_the_module() {
    let setup = Setup::start().await;
    let module = setup.module();
    let names = async || {
        let pairs = setup.pairs.list(String::new()).await.unwrap();
        pairs.into_iter().map(|(name, _)| name).collect::<Vec<_>>()
    };
    let before = names().await;
    module.step(START).await.unwrap();
    let mut new = names().await;
    new.retain(|name| !before.contains(name));
    assert_eq!(
        new,
        [
            "modules/acme/default/state/account",
            "modules/acme/default/state/certificate",
            "modules/acme/default/state/order"
        ]
    );
    let Health { details, .. } = module.health().await;
    let shown = format!("{details:?} {:?}", *module.offer().borrow());
    assert!(
        !shown.contains("PRIVATE") && !shown.contains("secret-account"),
        "{shown}"
    );
}

#[tokio::test]
async fn renews_the_certificate_in_time() {
    let setup = Setup::start().await;
    let module = setup.module();
    module.step(START).await.unwrap();
    let first = certificate_of(&module).unwrap();
    module.step(RENEWAL - 1).await.unwrap();
    assert_eq!(setup.orders(), 1);
    assert!(Arc::ptr_eq(&first, &certificate_of(&module).unwrap()));

    // The old one is still used if it can not be renewed.
    *setup.authority.fails.lock().unwrap() = true;
    module.step(RENEWAL).await.unwrap();
    assert_eq!(setup.orders(), 2);
    assert!(Arc::ptr_eq(&first, &certificate_of(&module).unwrap()));
    // Tried again later, with the same account.
    *setup.authority.fails.lock().unwrap() = false;
    let other = setup.module();
    other.step(RENEWAL + DAY).await.unwrap();
    // The new one also has to be renewed already, but not at once.
    module.step(RENEWAL + DAY).await.unwrap();
    module.step(RENEWAL + DAY + 60 * 60 - 1).await.unwrap();
    assert_eq!(setup.orders(), 3);
    assert_eq!(setup.authority.accounts.load(Ordering::Relaxed), 1);
    let second = certificate_of(&module).unwrap();
    assert_ne!(first.cert, second.cert);
    assert_eq!(certificate_of(&other).unwrap().cert, second.cert);

    // Not used after it has expired.
    *setup.authority.fails.lock().unwrap() = true;
    module.step(START + 90 * DAY).await.unwrap();
    assert!(certificate_of(&module).is_none());
}

#[tokio::test]
async fn renews_it_when_the_server_wants_it() {
    let setup = Setup::start().await;
    let module = setup.module();
    module.step(START).await.unwrap();
    *setup.authority.renewal.lock().unwrap() = Some(START + 10 * DAY);
    module.step(START + 9 * DAY).await.unwrap();
    assert_eq!(setup.orders(), 1);
    module.step(START + 10 * DAY).await.unwrap();
    assert_eq!(setup.orders(), 2);

    // But never too late.
    *setup.authority.renewal.lock().unwrap() = Some(START + 1000 * DAY);
    module.step(START + 74 * DAY).await.unwrap();
    assert_eq!(setup.orders(), 2);
    module.step(START + 75 * DAY).await.unwrap();
    assert_eq!(setup.orders(), 3);
}

#[tokio::test]
async fn waits_longer_after_each_failure() {
    let setup = Setup::start().await;
    *setup.authority.fails.lock().unwrap() = true;
    let modules = [setup.module(), setup.module()];
    let mut now = START;
    for (failures, minutes) in [5, 10, 20, 40, 80, 160, 320, 640, 720, 720]
        .iter()
        .enumerate()
    {
        modules[0].step(now).await.unwrap();
        assert_eq!(setup.orders(), failures + 1);
        let error = modules[1].details(now).await.unwrap().error;
        assert_eq!(error.unwrap(), "the domain is wrong");
        now += minutes * 60;
        // Also not another node.
        modules[1].step(now - 1).await.unwrap();
        assert_eq!(setup.orders(), failures + 1);
    }
    // A different domain does not have to wait.
    *setup.authority.fails.lock().unwrap() = false;
    setup.set("b.example.org", true).await;
    modules[1].step(now - 1).await.unwrap();
    assert!(certificate_of(&modules[1]).is_some());
    assert_eq!(modules[1].details(now).await.unwrap().error, None);
    // The other one does not use the certificate of the old domain.
    modules[0].step(now).await.unwrap();
    assert_eq!(
        modules[0].offer().borrow().domain.as_deref(),
        Some("b.example.org")
    );
}

#[tokio::test]
async fn another_node_takes_over() {
    let setup = Setup::start().await;
    let (stopped, other) = (setup.module(), setup.module());
    *setup.authority.hangs.lock().unwrap() = true;
    let step = timeout(Duration::from_secs(2), stopped.step(START)).await;
    assert!(step.is_err());
    // The proof is still there, because the server can ask any node for it.
    other.step(START).await.unwrap();
    assert_eq!(other.proof("token").await.as_deref(), Some("proof"));
    assert_eq!(other.proof("other").await, None);
    *setup.authority.hangs.lock().unwrap() = false;

    other.step(START + RESERVATION - 1).await.unwrap();
    assert_eq!(setup.orders(), 1);
    other.step(START + RESERVATION).await.unwrap();
    assert_eq!(setup.orders(), 2);
    assert!(certificate_of(&other).is_some());
    assert_eq!(other.proof("token").await, None);
}

#[tokio::test]
async fn module_4_shows_a_port_that_can_not_be_used() {
    let setup = Setup::start().await;
    let module = setup.module();
    module.step(seconds_since_1970()).await.unwrap();
    module.report_port(443, Some("The port is taken.".to_string()));
    assert_eq!(module.health().await.status, HealthStatus::Degraded);
    let error = module.details(START).await.unwrap().error;
    assert_eq!(error.unwrap(), "The port is taken.");
    module.report_port(443, None);
    assert_eq!(module.details(START).await.unwrap().error, None);
}

#[test]
fn unusable_certificates_are_refused() {
    let [first, second] = [issue("a.example.org"), issue("a.example.org")];
    let parse = |chain: &str, private_key: &str| {
        let stored = Stored {
            domain: "a.example.org".to_string(),
            server: String::new(),
            chain: chain.to_string(),
            private_key: private_key.to_string(),
        };
        Certificate::parse(stored).map(|certificate| certificate.expires_at)
    };
    assert_eq!(
        parse(&first.chain, &first.private_key).unwrap(),
        START + 90 * DAY
    );
    assert!(parse(&first.chain, &second.private_key).is_err());
    assert!(parse("", &first.private_key).is_err());
    assert!(parse(&first.chain, "").is_err());
}

#[tokio::test]
async fn replaces_a_damaged_certificate_and_account() {
    let setup = Setup::start().await;
    for damaged in [
        "{}".to_string(),
        json!({
            "domain": "a.example.org",
            "server": authority::lets_encrypt(false),
            "chain": "private",
            "private_key": "private",
        })
        .to_string(),
    ] {
        for name in ["certificate", "account"] {
            let key = format!("modules/acme/default/state/{name}");
            setup.pairs.set(key, damaged.clone()).await.unwrap();
        }
        let orders = setup.orders();
        let module = setup.module();
        module.step(START).await.unwrap();
        assert_eq!(setup.orders(), orders + 1);
        assert!(certificate_of(&module).is_some());
        let order = "modules/acme/default/state/order".to_string();
        setup.pairs.delete(order).await.unwrap();
    }
}

#[tokio::test]
async fn makes_a_new_account_if_the_server_does_not_know_it_anymore() {
    let setup = Setup::start().await;
    setup.module().step(START).await.unwrap();
    let accounts = || setup.authority.accounts.load(Ordering::Relaxed);
    assert_eq!((accounts(), setup.orders()), (1, 1));

    setup.authority.forgotten.store(1, Ordering::Relaxed);
    let module = setup.module();
    module.step(RENEWAL).await.unwrap();
    assert_eq!((accounts(), setup.orders()), (2, 2));

    // Only once for each attempt, because the number of accounts is limited.
    setup.authority.forgotten.store(99, Ordering::Relaxed);
    setup.set("b.example.org", true).await;
    let module = setup.module();
    assert!(module.step(RENEWAL + DAY).await.is_err() || certificate_of(&module).is_none());
    assert_eq!((accounts(), setup.orders()), (3, 2));
}

#[tokio::test]
async fn a_certificate_that_could_not_be_stored_is_not_ordered_again() {
    let setup = Setup::start().await;
    let module = setup.module();
    module.state.fails.store(true, Ordering::Relaxed);
    for _ in 0..3 {
        assert!(module.step(START).await.is_err());
        assert!(certificate_of(&module).is_none());
    }
    module.state.fails.store(false, Ordering::Relaxed);
    module.step(START).await.unwrap();
    assert!(certificate_of(&module).is_some());
    assert_eq!(setup.orders(), 1);

    // Of no use for another domain.
    let old = module.state.certificate().await.unwrap().unwrap();
    *module.unsaved.lock().unwrap() = Some(old);
    setup.set("b.example.org", true).await;
    module.step(START).await.unwrap();
    assert_eq!(setup.orders(), 2);
}
