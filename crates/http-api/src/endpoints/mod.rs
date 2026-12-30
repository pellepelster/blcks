//! All endpoints below `/v1`.

mod grocery;
mod health;
mod key_value;
mod login;
mod session;
mod settings;
mod users;

pub(crate) use self::settings::{DescribedSettings, describe as describe_settings};

use std::sync::Arc;

use axum::extract::{ConnectInfo, Path, State};
use axum::http::{Method, StatusCode};
use axum::{Extension, Json};
use blcks_authentication::{LoginInfo, Permission, Principal, Role};
use blcks_module::{BoxError, Module, module_key, module_path};
use blcks_module_cluster::RaftClusterModule;
use blcks_module_grocery::GroceryModule;
use blcks_module_settings::SettingsModule;
use blcks_module_users::UsersModule;

use crate::ApiState;
use crate::gate::{Endpoint, LoginEndpoint};
use crate::openapi;

pub(crate) type ApiError = (StatusCode, String);

pub(crate) fn unexpected(error: impl ToString) -> ApiError {
    (StatusCode::INTERNAL_SERVER_ERROR, error.to_string())
}

/// The part of a path that only administrators can use.
const ADMIN: &str = "admin";

#[derive(Clone, Default)]
pub(crate) struct Endpoints {
    /// Need a token.
    pub(crate) protected: Vec<Endpoint<Arc<ApiState>>>,
    /// The only ones that can be used without a token.
    pub(crate) public: Vec<LoginEndpoint<Arc<ApiState>>>,
}

impl Endpoints {
    /// Fails if a path could belong to different modules, or to none (MODULE-5).
    pub(crate) fn new(
        cluster: &RaftClusterModule,
        users: &Arc<UsersModule>,
        grocery: Option<&Arc<GroceryModule>>,
        settings: &SettingsModule,
        modules: &[Arc<dyn Module>],
        logins: &[LoginInfo],
    ) -> Result<Self, BoxError> {
        let mut all = Self::without_module().with_admin_paths();
        let reserved = all.first_parts();
        for module in modules {
            let key = module_key(&**module);
            openapi::add_module_health(&**module);
            let mut own = Self::default();
            if key == module_key(cluster) {
                own.add(Self::of_the_cluster());
            }
            if key == module_key(&**users) {
                own.add(Self::of_the_users(users));
            }
            if let Some(grocery) = grocery.filter(|grocery| key == module_key(&***grocery)) {
                own.add(Self::of_the_grocery_lists(grocery));
            }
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
            if can_be_off || module.admin_settings().is_some() {
                endpoints.add(Self::of_admin_settings(settings, module));
            }
            if can_be_off {
                // Its sessions would still be accepted.
                if is_login {
                    return Err(format!("the login {key} can not be turned off").into());
                }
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
            } else if endpoints.first_parts().contains(&module.id().to_string()) {
                format!("the ID of the module {key} is already used by one of its endpoints")
            } else {
                all.add(endpoints.below(&module_path(&**module)));
                continue;
            };
            return Err(error.into());
        }
        Ok(all)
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
            "/settings",
            Permission::SettingsRead,
            settings::list,
            settings::describe_list,
        );
        let own_settings = Endpoint::new(
            Method::GET,
            "/settings",
            Permission::OwnSettings,
            settings::list_own,
            settings::describe_list_own,
        );
        const SESSION: &str = "/session";
        let (own, describe) = (Permission::OwnSession, session::describe_read);
        let session = Endpoint::new(Method::GET, SESSION, own, session::read, describe);
        let describe = session::describe_end;
        let end_session = Endpoint::new(Method::DELETE, SESSION, own, session::end, describe);
        let start_app = Endpoint::new(
            Method::POST,
            "/session/app",
            own,
            session::start_app,
            session::describe_start_app,
        );
        const APP_CODE: &str = "/session/app/code";
        let create_app_code = Endpoint::new(
            Method::POST,
            APP_CODE,
            own,
            session::create_app_code,
            session::describe_create_app_code,
        );
        let app_code_status = Endpoint::new(
            Method::GET,
            APP_CODE,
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
            protected: vec![
                health,
                session,
                end_session,
                start_app,
                create_app_code,
                app_code_status,
                settings,
                own_settings,
            ],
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
            protected: vec![Endpoint::new(
                Method::GET,
                path,
                permission,
                handler,
                |operation| health::describe_module_health(operation, key),
            )],
            public: Vec::new(),
        }
    }

    fn of_admin_settings(all: &SettingsModule, module: &Arc<dyn Module>) -> Self {
        use Permission::{SettingsRead, SettingsWrite};
        use settings::{describe_read, describe_write};
        const PATH: &str = "/settings";
        let (module_type, id) = (module.module_type(), module.id());
        let store = all.of(module_type, id, module.enabled_setting());
        let first = (store.clone(), module.clone());
        let second = (store, module.clone());
        let read = move || settings::read(first.0, first.1);
        let write = move |Json(changes)| settings::write(second.0, second.1, changes);
        Self {
            protected: vec![
                Endpoint::new(Method::GET, PATH, SettingsRead, read, describe_read),
                Endpoint::new(Method::PUT, PATH, SettingsWrite, write, describe_write),
            ],
            public: Vec::new(),
        }
    }

    /// Always those of the user who sends the request, so nobody can name another one.
    fn of_user_settings(all: &SettingsModule, module: &Arc<dyn Module>) -> Self {
        use Permission::OwnSettings;
        use settings::{describe_read_own, describe_write_own, read_own, write_own};
        const PATH: &str = "/settings";
        let store = all.of_users(module.module_type(), module.id());
        let first = (store, module.clone());
        let second = first.clone();
        let read = move |Extension::<Principal>(principal)| read_own(first.0, first.1, principal);
        let write = move |Extension::<Principal>(principal), Json(changes)| {
            write_own(second.0, second.1, principal, changes)
        };
        Self {
            protected: vec![
                Endpoint::new(Method::GET, PATH, OwnSettings, read, describe_read_own),
                Endpoint::new(Method::PUT, PATH, OwnSettings, write, describe_write_own),
            ],
            public: Vec::new(),
        }
    }

    fn of_the_cluster() -> Self {
        use Permission::{DataRead, DataWrite, HealthRead};
        use health::{describe_status, status};
        use key_value::{delete, describe_delete, describe_read, describe_write, read, write};
        const KEY: &str = "/kv/{key}";
        Self {
            protected: vec![
                Endpoint::new(Method::GET, "/status", HealthRead, status, describe_status),
                Endpoint::new(Method::GET, KEY, DataRead, read, describe_read),
                Endpoint::new(Method::PUT, KEY, DataWrite, write, describe_write),
                Endpoint::new(Method::DELETE, KEY, DataWrite, delete, describe_delete),
            ],
            public: Vec::new(),
        }
    }

    fn of_the_users(users: &Arc<UsersModule>) -> Self {
        use Permission::{UsersRead, UsersWrite};
        use users::{add, delete, describe_add, describe_delete, describe_list, list};
        use users::{describe_sign_out, sign_out};
        const SIGN_OUT: &str = "/accounts/{id}/sign-out";
        const LIST: &str = "/accounts";
        const ONE: &str = "/accounts/{id}";
        let (first, second, third) = (users.clone(), users.clone(), users.clone());
        let fourth = users.clone();
        let list = move || list(first);
        let add = move |Json(user)| add(second, user);
        let delete = move |Path(id)| delete(third, id);
        let sign_out = move |Path(id)| sign_out(fourth, id);
        Self {
            protected: vec![
                Endpoint::new(Method::GET, LIST, UsersRead, list, describe_list),
                Endpoint::new(Method::POST, LIST, UsersWrite, add, describe_add),
                Endpoint::new(Method::DELETE, ONE, UsersWrite, delete, describe_delete),
                Endpoint::new(
                    Method::POST,
                    SIGN_OUT,
                    UsersWrite,
                    sign_out,
                    describe_sign_out,
                ),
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
    pub(crate) fn only_while_on(mut self, module: &Arc<dyn Module>) -> Self {
        for endpoint in &mut self.protected {
            endpoint.only_while_on = Some(module.clone());
        }
        self
    }

    pub(crate) fn add(&mut self, other: Self) {
        self.protected.extend(other.protected);
        self.public.extend(other.public);
    }

    /// Everything that is only for administrators is below `admin` (MODULE-5). The permission decides, so an
    /// endpoint can not be at the wrong place.
    fn with_admin_paths(mut self) -> Self {
        for endpoint in &mut self.protected {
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
        let protected = self.protected.iter_mut().map(|endpoint| &mut endpoint.path);
        let public = self.public.iter_mut().map(|endpoint| &mut endpoint.path);
        protected.chain(public)
    }
}
