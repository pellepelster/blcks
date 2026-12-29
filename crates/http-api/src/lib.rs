//! Local HTTP API to read and change the replicated data, and the web app. The only HTTP server of a
//! node.
//!
//! It is not encrypted, so it must only be reachable from the same machine. All requests need a
//! token with the permission of the endpoint, except for the files of the web app and the endpoints
//! to log in.

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

mod app_codes;
mod endpoints;
mod gate;
mod headers;
mod openapi;
#[cfg(test)]
mod tests;
mod web_app;

use std::sync::Arc;

use aide::openapi::OpenApi;
use axum::Router;
use axum::middleware;
use blcks_authentication::Authenticator;
use blcks_core::NodeHealth;
use blcks_module::{BoxError, Module};
use blcks_module_cluster::RaftClusterModule;
use blcks_module_grocery::GroceryModule;
use blcks_module_users::UsersModule;
use blcks_raft::{KeyValueStore, Node};
use tokio::net::TcpListener;

use crate::app_codes::AppCodes;
use crate::endpoints::{DescribedSettings, Endpoints};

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
    described_settings: Vec<DescribedSettings>,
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

    /// Has endpoints for all `modules`, which include the ones of the cluster, of the users and of the
    /// grocery lists, if this node has them, and those to log in. Fails
    /// if the name of a module can not be used in a path (MODULE-5).
    pub fn new(
        cluster: &RaftClusterModule,
        users: &Arc<UsersModule>,
        grocery: Option<&Arc<GroceryModule>>,
        modules: &[Arc<dyn Module>],
        health: NodeHealth,
        authenticator: Authenticator,
        with_ui: bool,
    ) -> Result<Self, BoxError> {
        openapi::begin();
        let endpoints = Endpoints::new(cluster, users, grocery, modules, &authenticator.list())?;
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
                health,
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
    pub async fn serve(self, listener: TcpListener) -> Result<(), BoxError> {
        Ok(axum::serve(listener, router(self)).await?)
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
        .layer(middleware::map_response(headers::protect))
        .with_state(api.state)
}
