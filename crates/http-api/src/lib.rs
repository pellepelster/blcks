//! Local HTTP API to read and change the replicated data, and the web app. The only HTTP server of a
//! node.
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

use std::sync::Arc;

use axum::Router;
use axum::middleware;
use blcks_authentication::Authenticator;
use blcks_core::NodeHealth;
use blcks_module::BoxError;
use blcks_raft::{KeyValueStore, Node};
use tokio::net::TcpListener;

use crate::endpoints::{endpoints, login_endpoints};

/// Shows the modules of a node to the outside, but is none itself.
pub struct Api {
    node: Arc<Node>,
    key_value: KeyValueStore,
    health: NodeHealth,
    authenticator: Arc<Authenticator>,
    with_ui: bool,
}

impl Api {
    /// Whether this binary contains the web app.
    pub fn has_ui() -> bool {
        web_app::is_included()
    }

    pub fn new(
        node: Arc<Node>,
        health: NodeHealth,
        authenticator: Authenticator,
        with_ui: bool,
    ) -> Self {
        Self {
            key_value: KeyValueStore::new(node.clone()),
            node,
            health,
            authenticator: Arc::new(authenticator),
            with_ui,
        }
    }

    /// Answers requests, and only ends if that fails.
    pub async fn serve(self, listener: TcpListener) -> Result<(), BoxError> {
        Ok(axum::serve(listener, router(Arc::new(self))).await?)
    }
}

/// Nothing else may be added here, because it would be accessible without a token.
fn router(api: Arc<Api>) -> Router {
    let protected = gate::protect(endpoints(), login_endpoints(), api.authenticator.clone());
    let mut router = Router::new().nest("/v1", protected);
    if api.with_ui {
        router = router.fallback(web_app::serve);
    }
    router
        .layer(middleware::map_response(headers::protect))
        .with_state(api)
}
