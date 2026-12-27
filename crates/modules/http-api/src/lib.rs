//! Local HTTP API to read and change the replicated data, and the web app. The only HTTP server of a
//! node (MODULE-9).
//!
//! It is not encrypted, so it must only be reachable from the same machine. All requests need a
//! token with the permission of the endpoint, except for the files of the web app and the endpoints
//! to log in.

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

mod gate;
mod headers;
mod login;
#[cfg(test)]
mod tests;
pub mod ui;

use std::sync::{Arc, Mutex};

use async_trait::async_trait;
use axum::extract::{Path, State};
use axum::http::{Method, StatusCode};
use axum::middleware;
use axum::{Json, Router};
use blcks_authentication::{Authenticator, Permission};
use blcks_core::registry::{HealthReport, ModuleHealth, NodeHealth};
use blcks_key_value::KeyValueStore;
use blcks_module::{BoxError, Health, HealthStatus, Module, ModuleId};
use blcks_raft::{Node, NodeStatus, WriteError};
use serde::Serialize;
use serde_json::{Value, json};
use tokio::net::TcpListener;

use crate::gate::{Endpoint, LoginEndpoint};

type ApiError = (StatusCode, String);

pub const ID: ModuleId = ModuleId::new("api");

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

/// All endpoints of the API that need a token, below `/v1`.
fn endpoints() -> Vec<Endpoint<Arc<ApiModule>>> {
    use Permission::{DataRead, DataWrite, HealthRead};
    vec![
        Endpoint::new(Method::GET, "/status", HealthRead, status),
        Endpoint::new(Method::GET, "/health", HealthRead, cluster_health),
        Endpoint::new(Method::GET, "/health/{module}", HealthRead, module_health),
        Endpoint::new(Method::GET, "/kv/{key}", DataRead, read),
        Endpoint::new(Method::PUT, "/kv/{key}", DataWrite, write),
        Endpoint::new(Method::DELETE, "/kv/{key}", DataWrite, delete),
    ]
}

/// The only endpoints that can be used without a token (MODULE-7), below `/v1`.
fn login_endpoints() -> Vec<LoginEndpoint<Arc<ApiModule>>> {
    vec![
        LoginEndpoint::new(Method::GET, "/logins", login::list),
        LoginEndpoint::new(Method::POST, "/logins/{id}/begin", login::begin),
        LoginEndpoint::new(Method::POST, "/logins/{id}/complete", login::complete),
    ]
}

/// Nothing else may be added here, because it would be accessible without a token (MODULE-7).
fn router(api: Arc<ApiModule>) -> Router {
    let protected = gate::protect(endpoints(), login_endpoints(), api.authenticator.clone());
    let mut router = Router::new().nest("/v1", protected);
    if api.with_ui {
        router = router.fallback(ui::serve);
    }
    router
        .layer(middleware::map_response(headers::protect))
        .with_state(api)
}

async fn status(State(api): State<Arc<ApiModule>>) -> Json<Value> {
    let node = &api.node;
    let metrics = node.metrics();
    let membership = &metrics.membership_config;
    let members: Vec<_> = membership
        .nodes()
        .map(|(id, member)| {
            json!({
                "id": node.node_id_of(*id),
                "address": member.address,
                "voter": membership.voter_ids().any(|voter| voter == *id),
                "connected": node.is_connected(*id),
            })
        })
        .collect();
    Json(json!({
        "id": node.node_id(),
        "leader": metrics.current_leader.map(|id| node.node_id_of(id)),
        "term": metrics.current_term,
        "last_applied": metrics.last_applied.map(|log_id| log_id.index()),
        "members": members,
    }))
}

#[derive(Serialize)]
struct ClusterHealth {
    /// The one of the node that answers, which also depends on the nodes that it can reach.
    status: HealthStatus,
    /// All nodes of the cluster, as the node that answers last heard of them.
    nodes: Vec<NodeStatus>,
}

async fn cluster_health(State(api): State<Arc<ApiModule>>) -> (StatusCode, Json<ClusterHealth>) {
    let HealthReport { status, modules } = api.health.check().await;
    let mut nodes = api.node.cluster_health();
    // Checked right now, so that it always fits to the status.
    if let Some(own) = nodes.iter_mut().find(|node| node.is_self) {
        own.status = Some(status);
        own.modules = modules;
        own.age_seconds = Some(0);
        own.error = None;
    }
    (status_code(status), Json(ClusterHealth { status, nodes }))
}

async fn module_health(
    State(api): State<Arc<ApiModule>>,
    Path(id): Path<String>,
) -> Result<(StatusCode, Json<ModuleHealth>), ApiError> {
    let module = (api.health.check_module(&id).await)
        .ok_or((StatusCode::NOT_FOUND, "module not found".to_string()))?;
    Ok((status_code(module.health.status), Json(module)))
}

fn status_code(status: HealthStatus) -> StatusCode {
    match status {
        HealthStatus::Healthy | HealthStatus::Degraded => StatusCode::OK,
        HealthStatus::Unavailable => StatusCode::SERVICE_UNAVAILABLE,
    }
}

/// Reads the data of this node, which can lag behind the leader.
async fn read(
    State(api): State<Arc<ApiModule>>,
    Path(key): Path<String>,
) -> Result<String, ApiError> {
    api.key_value
        .get(key)
        .await
        .map_err(|error| (StatusCode::INTERNAL_SERVER_ERROR, error.to_string()))?
        .ok_or((StatusCode::NOT_FOUND, "key not found".to_string()))
}

async fn write(
    State(api): State<Arc<ApiModule>>,
    Path(key): Path<String>,
    value: String,
) -> Result<StatusCode, ApiError> {
    changed(api.key_value.set(key, value).await)
}

async fn delete(
    State(api): State<Arc<ApiModule>>,
    Path(key): Path<String>,
) -> Result<StatusCode, ApiError> {
    changed(api.key_value.delete(key).await)
}

fn changed(result: Result<(), WriteError>) -> Result<StatusCode, ApiError> {
    match result {
        Ok(()) => Ok(StatusCode::NO_CONTENT),
        Err(error) => {
            let status = match error {
                WriteError::NoLeader => StatusCode::SERVICE_UNAVAILABLE,
                WriteError::Unconfirmed => StatusCode::GATEWAY_TIMEOUT,
                WriteError::Failed(_) => StatusCode::INTERNAL_SERVER_ERROR,
            };
            Err((status, error.to_string()))
        }
    }
}
