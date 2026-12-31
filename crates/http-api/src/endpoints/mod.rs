//! All endpoints below `/v1`.

mod health;
mod login;
mod session;
mod settings;

pub(crate) use self::health::{HealthStatusResponse, ModuleHealthResponse, NodeResponse};
pub(crate) use self::settings::{ConfigurationResponse, describe as describe_settings};

use std::sync::Arc;

use axum::extract::{ConnectInfo, State};
use axum::http::{HeaderMap, Method};
use axum::{Extension, Json};
use blcks_authentication::LoginInfo;
use blcks_endpoint::{Endpoint, Permission, Principal, Role, language_of};
use blcks_module::{BoxError, Module, module_key, module_path};
use blcks_module_settings::SettingsModule;

use crate::constants::{ADMIN, APP_CODE_PATH, CONFIGURATION_PATH, SESSION_PATH, SETTINGS_PATH};
use crate::gate::{LoginEndpoint, ProtectedEndpoint};
use crate::openapi;

#[derive(Clone, Default)]
pub(crate) struct Endpoints {
    /// Need a token.
    pub(crate) protected: Vec<ProtectedEndpoint>,
    /// The only ones that can be used without a token.
    pub(crate) public: Vec<LoginEndpoint>,
}

impl Endpoints {
    /// Fails if a path could belong to different modules, or to none (MODULE-5).
    pub(crate) fn new(
        settings: &SettingsModule,
        modules: &[Arc<dyn Module>],
        logins: &[LoginInfo],
    ) -> Result<Self, BoxError> {
        let mut all = Self::without_module().with_admin_paths();
        let reserved = all.first_parts();
        for module in modules {
            let key = module_key(&**module);
            openapi::add_module_health(&**module);
            let mut own = Self::with_token(module.clone().endpoints());
            let is_login = logins.iter().any(|login| login.id == key);
            if is_login {
                own.add(Self::of_a_login(&key));
            }
            if module.user_settings().is_some() {
                own.add(Self::of_user_settings(settings, module));
            }
            // These two also answer while the module is turned off.
            let mut endpoints = Self::of_all_modules(&key);
            let can_be_off = module.enabled_setting().is_some();
            if can_be_off || module.configuration().is_some() {
                endpoints.add(Self::of_configuration(settings, module));
            }
            if can_be_off {
                own = own.only_while_on(module);
            }
            endpoints.add(own);
            let mut endpoints = endpoints.with_admin_paths();

            let module_type = module.module_type().to_string();
            let is_group = |name: &str| {
                let mut groups = modules.iter().filter_map(|module| module.group());
                groups.any(|group| group.to_string() == name)
            };
            let group = module.group().map(|group| group.to_string());
            let error = if reserved.contains(&module_type) || is_group(&module_type) {
                format!("the type of the module {key} is already used by the API")
            } else if group.is_some_and(|group| reserved.contains(&group)) {
                format!("the group of the module {key} is already used by the API")
            } else if (module.id())
                .is_some_and(|id| endpoints.first_parts().contains(&id.to_string()))
            {
                format!("the ID of the module {key} is already used by one of its endpoints")
            } else {
                all.add(endpoints.below(&module_path(&**module)));
                continue;
            };
            return Err(error.into());
        }
        Ok(all)
    }

    /// None of them can be used without a token.
    fn with_token(endpoints: Vec<Endpoint>) -> Self {
        let endpoints = endpoints.into_iter().map(Endpoint::with_any_state);
        Self {
            protected: endpoints.map(ProtectedEndpoint::from).collect(),
            public: Vec::new(),
        }
    }

    /// Everything else belongs to a module.
    fn without_module() -> Self {
        let (path, permission) = ("/health", Permission::HealthRead);
        let health = Endpoint::new(
            Method::GET,
            path,
            permission,
            health::cluster_health,
            health::describe_cluster_health,
        );
        let settings = Endpoint::new(
            Method::GET,
            CONFIGURATION_PATH,
            Permission::ConfigurationRead,
            settings::list,
            settings::describe_list,
        );
        let own_settings = Endpoint::new(
            Method::GET,
            SETTINGS_PATH,
            Permission::OwnSettings,
            settings::list_own,
            settings::describe_list_own,
        );
        let (own, describe) = (Permission::OwnSession, session::describe_read);
        let session = Endpoint::new(Method::GET, SESSION_PATH, own, session::read, describe);
        let describe = session::describe_end;
        let end_session = Endpoint::new(Method::DELETE, SESSION_PATH, own, session::end, describe);
        let start_app = Endpoint::new(
            Method::POST,
            "/session/app",
            own,
            session::start_app,
            session::describe_start_app,
        );
        let create_app_code = Endpoint::new(
            Method::POST,
            APP_CODE_PATH,
            own,
            session::create_app_code,
            session::describe_create_app_code,
        );
        let app_code_status = Endpoint::new(
            Method::GET,
            APP_CODE_PATH,
            own,
            session::app_code_status,
            session::describe_app_code_status,
        );
        let logins = LoginEndpoint::new(Method::GET, "/logins", login::list, login::describe_list);
        // Belongs to no module, because the session was started by another login.
        let app = LoginEndpoint::new(
            Method::POST,
            "/logins/app",
            login::log_in_app,
            login::describe_log_in_app,
        );
        Self {
            protected: [
                health,
                session,
                end_session,
                start_app,
                create_app_code,
                app_code_status,
                settings,
                own_settings,
            ]
            .map(ProtectedEndpoint::from)
            .into(),
            public: vec![logins, app],
        }
    }

    fn of_all_modules(key: &str) -> Self {
        let (path, permission) = ("/health", Permission::HealthRead);
        let handler = {
            let key = key.to_string();
            move |State(api)| health::module_health(api, key)
        };
        Self {
            protected: vec![
                Endpoint::new(Method::GET, path, permission, handler, |operation| {
                    health::describe_module_health(operation, key)
                })
                .into(),
            ],
            public: Vec::new(),
        }
    }

    fn of_configuration(all: &SettingsModule, module: &Arc<dyn Module>) -> Self {
        use Permission::{ConfigurationRead, ConfigurationWrite};
        use settings::{describe_read, describe_write};
        let (module_type, id) = (module.module_type(), module.id());
        let store = all.of(module_type, id, module.enabled_setting());
        let first = (store.clone(), module.clone());
        let second = (store, module.clone());
        let read = move || settings::read(first.0, first.1);
        let write = move |headers: HeaderMap, Json(changes)| {
            settings::write(second.0, second.1, language_of(&headers), changes)
        };
        Self {
            protected: vec![
                Endpoint::new(
                    Method::GET,
                    CONFIGURATION_PATH,
                    ConfigurationRead,
                    read,
                    describe_read,
                )
                .into(),
                Endpoint::new(
                    Method::PUT,
                    CONFIGURATION_PATH,
                    ConfigurationWrite,
                    write,
                    describe_write,
                )
                .into(),
            ],
            public: Vec::new(),
        }
    }

    /// Always those of the user who sends the request, so nobody can name another one.
    fn of_user_settings(all: &SettingsModule, module: &Arc<dyn Module>) -> Self {
        use Permission::OwnSettings;
        use settings::{describe_read_own, describe_write_own, read_own, write_own};
        let store = all.of_users(module.module_type(), module.id());
        let first = (store, module.clone());
        let second = first.clone();
        let read = move |Extension::<Principal>(principal)| read_own(first.0, first.1, principal);
        let write = move |Extension::<Principal>(principal), Json(changes)| {
            write_own(second.0, second.1, principal, changes)
        };
        Self {
            protected: vec![
                Endpoint::new(
                    Method::GET,
                    SETTINGS_PATH,
                    OwnSettings,
                    read,
                    describe_read_own,
                )
                .into(),
                Endpoint::new(
                    Method::PUT,
                    SETTINGS_PATH,
                    OwnSettings,
                    write,
                    describe_write_own,
                )
                .into(),
            ],
            public: Vec::new(),
        }
    }

    fn of_a_login(key: &str) -> Self {
        use login::{describe_begin, describe_complete};
        let (first, second) = (key.to_string(), key.to_string());
        let begin = move |State(api)| login::begin(api, first);
        let complete = move |State(api), ConnectInfo(client), Json(answer)| {
            login::complete(api, second, client, answer)
        };
        Self {
            protected: Vec::new(),
            public: vec![
                LoginEndpoint::new(Method::POST, "/begin", begin, describe_begin),
                LoginEndpoint::new(Method::POST, "/complete", complete, describe_complete),
            ],
        }
    }

    /// The endpoints answer 409 while the module is turned off (MODULE-8).
    fn only_while_on(mut self, module: &Arc<dyn Module>) -> Self {
        for endpoint in &mut self.protected {
            endpoint.only_while_on = Some(module.clone());
        }
        self
    }

    fn add(&mut self, other: Self) {
        self.protected.extend(other.protected);
        self.public.extend(other.public);
    }

    /// Everything that is only for administrators is below `admin` (MODULE-5). The permission decides, so an
    /// endpoint can not be at the wrong place.
    fn with_admin_paths(mut self) -> Self {
        for ProtectedEndpoint { endpoint, .. } in &mut self.protected {
            if !Role::User.allows(endpoint.permission) {
                endpoint.path = format!("/{ADMIN}{}", endpoint.path);
            }
        }
        self
    }

    /// So no endpoint can leave out its module.
    fn below(mut self, module: &str) -> Self {
        for path in self.paths_mut() {
            *path = format!("/{module}{path}");
        }
        self
    }

    fn first_parts(&mut self) -> Vec<String> {
        let first = |path: &mut String| path.split('/').nth(1).map(str::to_string);
        self.paths_mut().filter_map(first).collect()
    }

    fn paths_mut(&mut self) -> impl Iterator<Item = &mut String> {
        let protected = self.protected.iter_mut();
        let protected = protected.map(|protected| &mut protected.endpoint.path);
        let public = self.public.iter_mut().map(|endpoint| &mut endpoint.path);
        protected.chain(public)
    }
}
