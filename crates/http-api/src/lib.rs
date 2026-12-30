//! HTTP API to read and change the replicated data, and the web apps. The only HTTP server of a node.
//!
//! The local address is not encrypted, so it must only be reachable from the same machine. Others can only use
//! HTTPS. All requests need a token with the permission of the endpoint, except for the files of the web apps and
//! the endpoints to log in.

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

mod app_codes;
mod endpoints;
mod failure;
mod gate;
mod headers;
mod openapi;
mod public;
#[cfg(test)]
mod tests;
mod texts;
mod web_app;

use std::net::SocketAddr;
use std::sync::Arc;

use aide::openapi::OpenApi;
use axum::Router;
use axum::middleware;
use blcks_authentication::Authenticator;
use blcks_core::{NodeHealth, Registry};
use blcks_module::{BoxError, Module};
use blcks_module_cluster::RaftClusterModule;
use blcks_module_grocery::GroceryModule;
use blcks_module_settings::SettingsModule;
use blcks_module_users::UsersModule;
use blcks_raft::{KeyValueStore, Node};
use tokio::net::TcpListener;

use crate::app_codes::AppCodes;
use crate::endpoints::{Endpoints, ModuleSettingsResponse};

pub use crate::public::PublicPorts;

/// Shows the modules of a node to the outside, but is none itself.
pub struct Api {
    state: Arc<ApiState>,
    endpoints: Endpoints,
    openapi: OpenApi,
    with_ui: bool,
}

/// What the endpoints need.
struct ApiState {
    node: Arc<Node>,
    key_value: KeyValueStore,
    /// Only of modules that have admin settings.
    described_settings: Vec<ModuleSettingsResponse>,
    modules_with_user_settings: Vec<Arc<dyn Module>>,
    health: NodeHealth,
    authenticator: Arc<Authenticator>,
    app_codes: AppCodes,
}

impl Api {
    /// Whether this binary contains the web apps.
    pub fn has_ui() -> bool {
        web_app::are_included()
    }

    /// Has endpoints for all modules of the registry, which include the ones of the cluster, of the users and of the
    /// grocery lists, if this node has them, and those to log in. Fails
    /// if the name of a module can not be used in a path (MODULE-5).
    pub fn new(
        cluster: &RaftClusterModule,
        users: &Arc<UsersModule>,
        grocery: Option<&Arc<GroceryModule>>,
        settings: &SettingsModule,
        registry: &Registry,
        authenticator: Authenticator,
        with_ui: bool,
    ) -> Result<Self, BoxError> {
        openapi::begin();
        let modules = registry.modules();
        let logins = authenticator.list();
        let endpoints = Endpoints::new(cluster, users, grocery, settings, modules, &logins)?;
        Ok(Self {
            openapi: openapi::finish(endpoints.clone(), modules),
            endpoints,
            state: Arc::new(ApiState {
                key_value: KeyValueStore::new(cluster.node.clone()),
                described_settings: endpoints::describe_settings(modules),
                modules_with_user_settings: (modules.iter())
                    .filter(|module| module.user_settings().is_some())
                    .cloned()
                    .collect(),
                node: cluster.node.clone(),
                health: registry.health(),
                authenticator: Arc::new(authenticator),
                app_codes: AppCodes::new(cluster),
            }),
            with_ui,
        })
    }

    /// Describes all endpoints as OpenAPI, except for the files of the web app.
    pub fn openapi(&self) -> String {
        let text = serde_json::to_string_pretty(&self.openapi);
        text.expect("it only contains text and numbers") + "\n"
    }

    /// Answers requests, and only ends if that fails.
    pub async fn serve(self, listener: TcpListener, public: PublicPorts) -> Result<(), BoxError> {
        let router = router(self);
        let local = router
            .clone()
            .into_make_service_with_connect_info::<SocketAddr>();
        tokio::select! {
            result = axum::serve(listener, local) => Ok(result?),
            () = public.serve(router) => Ok(()),
        }
    }
}

/// Nothing else may be added here, because it would be accessible without a token.
fn router(api: Api) -> Router {
    let protected = gate::protect(api.endpoints, api.state.authenticator.clone());
    let mut router = Router::new().nest("/v1", protected);
    if api.with_ui {
        router = router.fallback(web_app::serve);
    }
    router
        .layer(middleware::from_fn(failure::describe_errors))
        .layer(middleware::map_response(headers::protect))
        .with_state(api.state)
}
