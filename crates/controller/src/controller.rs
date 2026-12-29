//! Creates all parts of a node, and runs them.

use std::future::pending;
use std::net::SocketAddr;
use std::path::{Path, PathBuf};
use std::pin::Pin;
#[cfg(test)]
use std::sync::OnceLock;
use std::sync::{Arc, Mutex};

use blcks_authentication::{AuthenticationModule, Authenticator};
use blcks_core::{Registry, show_progress};
use blcks_encryption::Secret;
use blcks_encryption::envelope::StorageKey;
use blcks_http_api::{Api, PublicPorts};
use blcks_module::{BoxError, ControllerDataDirectory, ModuleId};
use blcks_module_acme::{AcmeModule, AcmeServer};
use blcks_module_authentication_admin_token::AdminTokenAuthenticationModule;
use blcks_module_authentication_dummy_user::DummyUserAuthenticationModule;
use blcks_module_authentication_email::EmailAuthenticationModule;
use blcks_module_cluster::{RaftClusterModule, storage};
use blcks_module_grocery::{GroceryModule, GroceryStorage};
use blcks_module_node_data::NodeDataModule;
use blcks_module_openrouter::OpenRouterModule;
use blcks_module_session_authority::{SessionAuthority, SessionAuthorityModule};
use blcks_module_settings::{SettingsFromFile, SettingsModule};
use blcks_module_users::UsersModule;
use blcks_object_data::RotationReport;
use blcks_raft::{Member, Node, PreSharedKey};
use tokio::net::TcpListener;
use tokio::sync::{Mutex as AsyncMutex, watch};

use crate::ended_sessions::ReplicatedEndedSessions;
use crate::rotation;
use crate::settings::{ClusterOptions, NoCluster};

/// The validated settings of a node.
pub(crate) struct ControllerOptions {
    pub(crate) controller_data_dir: PathBuf,
    pub(crate) cluster: ClusterOptions,
    /// Address of the HTTP API, and the token that gives access to it
    pub(crate) api: Option<(SocketAddr, Secret)>,
    pub(crate) ui: bool,
    /// Signs the sessions of all logins.
    pub(crate) sessions: SessionAuthority,
    /// Only used with an API.
    pub(crate) email_login: Option<EmailAuthenticationModule>,
    /// Whether this node has the grocery lists, which are not replicated.
    pub(crate) grocery: bool,
    /// Only for tests, `None` for the real one.
    pub(crate) openrouter_url: Option<String>,
    /// Where others can reach the API while there is a certificate.
    pub(crate) http_listen: SocketAddr,
    pub(crate) https_listen: SocketAddr,
    /// Replaces Let's Encrypt.
    pub(crate) acme_server: Option<AcmeServer>,
    /// Used in place of the admin settings of the cluster.
    pub(crate) settings_from_file: SettingsFromFile,
    /// Accepts credentials that everybody knows. Never possible in a release build.
    pub(crate) dummy_user: bool,
}

type Running = Pin<Box<dyn Future<Output = Result<(), BoxError>> + Send>>;

/// Can be used by several tasks at the same time, so that it can be stopped while it starts or runs.
pub(crate) struct Controller {
    /// Taken when it is started.
    options: Mutex<Option<ControllerOptions>>,
    /// Kept until the process ends, so that no other one uses the same files.
    registry: AsyncMutex<Registry>,
    /// The work of the API, `None` without one.
    api: AsyncMutex<Option<Running>>,
    #[cfg(test)]
    openapi: OnceLock<String>,
    stopped: watch::Sender<bool>,
}

impl Controller {
    pub(crate) fn new(options: ControllerOptions) -> Self {
        Self {
            options: Mutex::new(Some(options)),
            registry: AsyncMutex::default(),
            api: AsyncMutex::default(),
            #[cfg(test)]
            openapi: OnceLock::new(),
            stopped: watch::Sender::new(false),
        }
    }

    /// Opens the data directory, and starts all modules, only possible once. Fails with `NoCluster` if
    /// the node would have nothing to do. Ends early, and without an error, if it is stopped.
    pub(crate) async fn start(&self) -> Result<(), BoxError> {
        let options = self.options.lock().unwrap().take();
        let ControllerOptions {
            controller_data_dir,
            cluster,
            api,
            ui,
            sessions,
            email_login,
            grocery,
            openrouter_url,
            http_listen,
            https_listen,
            acme_server,
            settings_from_file,
            dummy_user,
        } = options.ok_or("it was already started")?;
        let ClusterOptions {
            secret,
            controller_id,
            advertise_address,
            listen,
            bootstrap,
            peers,
        } = cluster;
        let storage_key = StorageKey::derive(&secret);
        let key = PreSharedKey::derive(&secret);
        // Everybody knows its credentials, so it must never be part of a release.
        let dummy_login = (cfg!(debug_assertions) && dummy_user)
            .then(|| DummyUserAuthenticationModule::new(sessions.clone()));
        // Only the keys are needed from now on.
        drop(secret);

        let directory = ControllerDataDirectory::new(controller_data_dir);
        let not_opened =
            |error: BoxError| format!("could not open {}: {error}", directory.path().display());
        let needs_cluster = !bootstrap && peers.is_empty();
        // Before anything is stored, so that the next start can use a different secret.
        if needs_cluster
            && !storage::exists(&directory).map_err(|error| not_opened(error.into()))?
        {
            return Err(NoCluster.into());
        }
        let node_data =
            NodeDataModule::open(&directory).map_err(|error| not_opened(error.into()))?;
        let storage = rotation::open_storage(&directory, &storage_key).map_err(not_opened)?;
        if needs_cluster && !storage.has_joined().await? {
            return Err(NoCluster.into());
        }
        // Before the node can be reached, so that it does not start without its lists.
        let grocery = grocery
            .then(|| GroceryStorage::open(&directory, std::slice::from_ref(&storage_key)))
            .transpose()
            .map_err(|error| format!("could not open the grocery lists: {error}"))?;

        let mut registry = self.registry.lock().await;
        if *self.stopped.borrow() {
            return Ok(());
        }
        let listener = bind(listen).await?;
        let api = match api {
            Some((address, admin_token)) => Some((bind(address).await?, admin_token)),
            None => None,
        };

        let member = Member {
            node_id: controller_id,
            address: advertise_address,
        };
        let node = Node::start(storage, key, member, bootstrap, registry.health()).await?;
        println!(
            "node {} listening on {}",
            node.node_id(),
            listener.local_addr()?
        );
        for peer in peers {
            node.keep_connected(peer);
        }
        registry.start(node_data, self.stopped()).await?;
        let cluster = RaftClusterModule { node, listener };
        let cluster = registry.start(cluster, self.stopped()).await?;
        let settings = SettingsModule::new(&cluster, settings_from_file);
        let settings = registry.start(settings, self.stopped()).await?;
        let (module_type, enabled) = (OpenRouterModule::TYPE, OpenRouterModule::ENABLED);
        let own = settings.of(module_type, ModuleId::DEFAULT, Some(enabled));
        let openrouter = OpenRouterModule::new(own, openrouter_url.as_deref())?;
        let openrouter = registry.start(openrouter, self.stopped()).await?;
        let users = UsersModule::new(&cluster);
        let users = registry.start(users, self.stopped()).await?;
        let (module_type, enabled) = (AcmeModule::TYPE, AcmeModule::ENABLED);
        let own = settings.of(module_type, ModuleId::DEFAULT, Some(enabled));
        let acme = AcmeModule::new(&cluster, own, acme_server)?;
        let acme = registry.start(acme, self.stopped()).await?;
        let mut grocery_lists = None;
        if let Some(storage) = grocery {
            let (module_type, enabled) = (GroceryModule::TYPE, GroceryModule::ENABLED);
            let own = settings.of(module_type, ModuleId::DEFAULT, Some(enabled));
            let user_settings = settings.of_users(module_type, ModuleId::DEFAULT);
            let grocery =
                GroceryModule::new(storage, own, openrouter, users.clone(), user_settings);
            grocery_lists = Some(registry.start(grocery, self.stopped()).await?);
        }
        // After the users, who can log in.
        let mut logins: Vec<Arc<dyn AuthenticationModule>> = Vec::new();
        let mut api_listener = None;
        if let Some((listener, admin_token)) = api {
            api_listener = Some(listener);
            let sessions = SessionAuthorityModule::new(sessions);
            registry.start(sessions, self.stopped()).await?;
            let login = AdminTokenAuthenticationModule::new(admin_token);
            logins.push(registry.start(login, self.stopped()).await?);
            if let Some(login) = email_login {
                let ended = ReplicatedEndedSessions::new(&cluster, EmailAuthenticationModule::TYPE);
                let login = login
                    .with_users(users.clone())
                    .with_ended_sessions(Arc::new(ended));
                logins.push(registry.start(login, self.stopped()).await?);
            }
            if let Some(login) = dummy_login {
                println!("this is a debug build, which accepts the credentials of the dummy user");
                logins.push(registry.start(login, self.stopped()).await?);
            }
        }
        if let Some(listener) = api_listener {
            let logins = Authenticator::new(logins)?;
            let api = Api::new(
                &cluster,
                &users,
                grocery_lists.as_ref(),
                &settings,
                &registry,
                logins,
                ui,
            )?;
            let public = PublicPorts {
                acme,
                http: http_listen,
                https: https_listen,
            };
            let address = listener.local_addr()?;
            println!("API listening on http://{address}");
            if ui {
                println!("web app at http://{address}/console/");
            }
            #[cfg(test)]
            self.openapi.get_or_init(|| api.openapi());
            // Does nothing before it is polled.
            *self.api.lock().await = Some(Box::pin(api.serve(listener, public)));
        }
        Ok(())
    }

    /// The main loop. Runs the started modules and the API until it is stopped, or until one of them ends.
    pub(crate) async fn run(&self) -> Result<(), BoxError> {
        let mut registry = self.registry.lock().await;
        let mut api = self.api.lock().await;
        let serve = async {
            match &mut *api {
                Some(running) => running.await,
                None => pending().await,
            }
        };
        // All in the same task, so that a panic of the API also ends the program.
        tokio::select! {
            result = registry.run(self.stopped()) => result?,
            result = serve => result?,
        }
        println!("stopping");
        Ok(())
    }

    /// Lets `start` and `run` end, also if they are only called later. Connections and files are
    /// closed when the process ends, so it can not be started again.
    pub(crate) fn stop(&self) {
        self.stopped.send_replace(true);
    }

    async fn stopped(&self) {
        // Only fails without a sender, which exists as long as this.
        let _ = self.stopped.subscribe().wait_for(|stopped| *stopped).await;
    }
}

async fn bind(address: SocketAddr) -> Result<TcpListener, BoxError> {
    TcpListener::bind(address)
        .await
        .map_err(|error| format!("could not listen on {address}: {error}").into())
}

/// Changes the secret of the data directory. The node has to be stopped.
pub(crate) async fn rotate_secret(
    controller_data_dir: &Path,
    cluster_secret: Secret,
    new_cluster_secret: Secret,
    stop: impl Future<Output = ()>,
) -> Result<RotationReport, BoxError> {
    let (old, new) = (
        StorageKey::derive(&cluster_secret),
        StorageKey::derive(&new_cluster_secret),
    );
    // Only the keys are needed from now on.
    drop((cluster_secret, new_cluster_secret));
    let directory = ControllerDataDirectory::new(controller_data_dir);
    show_progress("rotation", stop, |progress| {
        rotation::rotate_secret(&directory, &old, &new, progress)
    })
    .await
}

#[cfg(test)]
mod tests {
    use std::time::Duration;

    use tempfile::TempDir;
    use tokio::time::{sleep, timeout};

    use super::*;
    use blcks_module_authentication_email::{Encryption, SmtpOptions};

    fn options(directory: &TempDir, bootstrap: bool) -> ControllerOptions {
        ControllerOptions {
            controller_data_dir: directory.path().to_path_buf(),
            cluster: ClusterOptions {
                secret: Secret::new("0123456789abcdef".repeat(2)).unwrap(),
                controller_id: "node".to_string(),
                advertise_address: None,
                listen: "127.0.0.1:0".parse().unwrap(),
                bootstrap,
                peers: Vec::new(),
            },
            api: None,
            ui: false,
            sessions: SessionAuthority::derive(&Secret::new("0123456789abcdef".repeat(2)).unwrap()),
            email_login: None,
            grocery: false,
            openrouter_url: None,
            http_listen: "127.0.0.1:0".parse().unwrap(),
            https_listen: "127.0.0.1:0".parse().unwrap(),
            acme_server: None,
            settings_from_file: SettingsFromFile::default(),
            dummy_user: false,
        }
    }

    async fn ends(controller: &Controller) {
        timeout(Duration::from_secs(10), controller.run())
            .await
            .expect("it did not stop")
            .unwrap();
    }

    #[tokio::test]
    async fn runs_until_it_is_stopped() {
        let directory = TempDir::new().unwrap();
        let mut with_grocery = options(&directory, true);
        with_grocery.grocery = true;
        let controller = Controller::new(with_grocery);
        controller.start().await.unwrap();
        assert!(controller.start().await.is_err());
        let running = timeout(Duration::from_millis(200), controller.run()).await;
        assert!(running.is_err());

        // The files stay locked while it runs.
        let key = StorageKey::derive(&options(&directory, true).cluster.secret);
        let directory = ControllerDataDirectory::new(directory.path());
        let error = GroceryStorage::open(&directory, &[key]).err();
        assert!(error.unwrap().to_string().contains("another process"));

        let stop = async {
            sleep(Duration::from_millis(50)).await;
            controller.stop();
        };
        tokio::join!(ends(&controller), stop);
    }

    /// Has to be extended for each new module. The types never change (MODULE-1).
    #[tokio::test]
    async fn module_1_all_modules_of_a_node_have_their_own_type() {
        let directory = TempDir::new().unwrap();
        let mut options = options(&directory, true);
        let admin_token = Secret::new("fedcba9876543210".repeat(2)).unwrap();
        options.api = Some(("127.0.0.1:0".parse().unwrap(), admin_token));
        options.dummy_user = true;
        options.email_login = Some(email_login());
        options.grocery = true;
        let controller = Controller::new(options);
        controller.start().await.unwrap();
        let health = controller.registry.lock().await.health();
        let mut expected = vec![
            "acme",
            "admin-token",
            "cluster",
            "email",
            "grocery",
            "module-settings",
            "node-data",
            "openrouter",
            "session-authority",
            "users",
        ];
        if cfg!(debug_assertions) {
            expected.insert(3, "dummy-user");
        }
        assert!(health.check().await.modules.into_keys().eq(expected));
    }

    fn email_login() -> EmailAuthenticationModule {
        let smtp = SmtpOptions {
            host: "localhost".to_string(),
            port: None,
            encryption: Encryption::None,
            username: None,
            password: None,
            from: "blcks@example.org".to_string(),
        };
        let sessions =
            SessionAuthority::derive(&Secret::new("0123456789abcdef".repeat(2)).unwrap());
        EmailAuthenticationModule::new(&["admin@example.org".to_string()], smtp, sessions).unwrap()
    }

    /// `mise run openapi` writes the file again.
    #[tokio::test]
    async fn openapi_json_describes_the_api() {
        let directory = TempDir::new().unwrap();
        let mut options = options(&directory, true);
        let admin_token = Secret::new("fedcba9876543210".repeat(2)).unwrap();
        options.api = Some(("127.0.0.1:0".parse().unwrap(), admin_token));
        options.email_login = Some(email_login());
        options.grocery = true;
        let controller = Controller::new(options);
        controller.start().await.unwrap();
        let current = controller.openapi.get().unwrap();
        let file = concat!(env!("CARGO_MANIFEST_DIR"), "/../../openapi.json");
        if std::env::var_os("BLCKS_WRITE_OPENAPI").is_some() {
            std::fs::write(file, current).unwrap();
        }
        let written = std::fs::read_to_string(file).unwrap_or_default();
        assert!(
            *current == written,
            "openapi.json is outdated, run `mise run openapi`"
        );
    }

    #[tokio::test]
    async fn ends_if_the_api_fails() {
        let directory = TempDir::new().unwrap();
        let controller = Controller::new(options(&directory, true));
        controller.start().await.unwrap();
        *controller.api.lock().await = Some(Box::pin(async { Err("broken".into()) }));
        let result = timeout(Duration::from_secs(10), controller.run()).await;
        assert_eq!(result.unwrap().unwrap_err().to_string(), "broken");
    }

    #[tokio::test]
    async fn starts_no_node_if_it_was_stopped_before() {
        let directory = TempDir::new().unwrap();
        let controller = Controller::new(options(&directory, true));
        controller.stop();
        controller.start().await.unwrap();
        ends(&controller).await;
        drop(controller);
        // It would belong to a cluster otherwise.
        let error = Controller::new(options(&directory, false)).start().await;
        assert!(error.unwrap_err().is::<NoCluster>());
    }

    #[tokio::test]
    async fn stores_nothing_without_a_cluster() {
        let directory = TempDir::new().unwrap();
        let mut wrong = options(&directory, false);
        wrong.cluster.secret = Secret::new("fedcba9876543210".repeat(2)).unwrap();
        let error = Controller::new(wrong).start().await.unwrap_err();
        assert!(error.is::<NoCluster>());
        assert_eq!(std::fs::read_dir(directory.path()).unwrap().count(), 0);
        // So the secret can still be corrected.
        let controller = Controller::new(options(&directory, true));
        controller.start().await.unwrap();
    }

    #[tokio::test]
    async fn needs_a_cluster_if_joining_was_interrupted() {
        let directory = TempDir::new().unwrap();
        let key = StorageKey::derive(&options(&directory, false).cluster.secret);
        let data = ControllerDataDirectory::new(directory.path());
        let storage = storage::open(&data, &key).unwrap();
        // Stored before the node becomes a member.
        storage.set_cluster_id(uuid::Uuid::new_v4()).await.unwrap();
        drop(storage);
        let error = Controller::new(options(&directory, false)).start().await;
        assert!(error.unwrap_err().is::<NoCluster>());
    }
}
