//! Local HTTP API to read and change the replicated data, and the web app. The only HTTP server of a
//! node (MODULE-9).
//!
//! It is not encrypted, so it must only be reachable from the same machine. All requests need a
//! token with the permission of the endpoint, except for the files of the web app and the endpoints
//! to log in.

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

mod endpoints;
mod gate;
mod headers;
#[cfg(test)]
mod tests;
mod web_app;

use std::sync::{Arc, Mutex};

use async_trait::async_trait;
use axum::Router;
use axum::middleware;
use blcks_authentication::Authenticator;
use blcks_core::NodeHealth;
use blcks_module::{BoxError, Health, HealthStatus, Module, ModuleId};
use blcks_raft::{KeyValueStore, Node};
use serde_json::json;
use tokio::net::TcpListener;

use crate::endpoints::{endpoints, login_endpoints};

const ID: ModuleId = ModuleId::new("api");

pub struct ApiModule {
    node: Arc<Node>,
    key_value: KeyValueStore,
    health: NodeHealth,
    authenticator: Arc<Authenticator>,
    /// Taken when the module is started.
    listener: Mutex<Option<TcpListener>>,
    with_ui: bool,
}

impl ApiModule {
    /// Whether this binary contains the web app.
    pub fn has_ui() -> bool {
        web_app::is_included()
    }

    pub fn new(
        node: Arc<Node>,
        health: NodeHealth,
        authenticator: Authenticator,
        listener: TcpListener,
        with_ui: bool,
    ) -> Self {
        Self {
            key_value: KeyValueStore::new(node.clone()),
            node,
            health,
            authenticator: Arc::new(authenticator),
            listener: Mutex::new(Some(listener)),
            with_ui,
        }
    }
}

#[async_trait]
impl Module for ApiModule {
    fn id(&self) -> ModuleId {
        ID
    }

    fn name(&self) -> &'static str {
        if self.with_ui {
            "API and web app"
        } else {
            "API"
        }
    }

    async fn health(&self) -> Health {
        Health::new(HealthStatus::Healthy, json!({ "web_app": self.with_ui }))
    }

    async fn start(self: Arc<Self>) -> Result<(), BoxError> {
        let listener = (self.listener.lock().unwrap().take()).ok_or("it was already started")?;
        Ok(axum::serve(listener, router(self)).await?)
    }
}

/// Nothing else may be added here, because it would be accessible without a token (MODULE-7).
fn router(api: Arc<ApiModule>) -> Router {
    let protected = gate::protect(endpoints(), login_endpoints(), api.authenticator.clone());
    let mut router = Router::new().nest("/v1", protected);
    if api.with_ui {
        router = router.fallback(web_app::serve);
    }
    router
        .layer(middleware::map_response(headers::protect))
        .with_state(api)
}
