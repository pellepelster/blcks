//! Local HTTP API to read and change the replicated data, and the web app.
//!
//! It is not encrypted, so it must only be reachable from the same machine. All requests need the
//! admin token, except for the files of the web app.

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

pub mod ui;

use std::sync::{Arc, Mutex};

use axum::extract::{Path, Request, State};
use axum::http::{StatusCode, header};
use axum::middleware::{self, Next};
use axum::response::Response;
use axum::routing::get;
use axum::{Json, Router};
use blcks_core::registry::{HealthReport, ModuleHealth, NodeHealth};
use blcks_core::secret::Secret;
use blcks_module_api::{BoxError, Health, HealthStatus, Module, ModuleId};
use blcks_module_cluster::model::Command;
use blcks_module_cluster::{Node, NodeStatus, WriteError};
use serde::Serialize;
use serde_json::{Value, json};
use subtle::ConstantTimeEq;
use tokio::net::TcpListener;

type ApiError = (StatusCode, String);

pub const ID: ModuleId = ModuleId::new("api");

pub struct ApiModule {
    node: Arc<Node>,
    health: NodeHealth,
    admin_token: Secret,
    /// Taken when the module is started.
    listener: Mutex<Option<TcpListener>>,
    with_ui: bool,
}

impl ApiModule {
    pub fn new(
        node: Arc<Node>,
        health: NodeHealth,
        admin_token: Secret,
        listener: TcpListener,
        with_ui: bool,
    ) -> Self {
        Self {
            node,
            health,
            admin_token,
            listener: Mutex::new(Some(listener)),
            with_ui,
        }
    }
}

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
        let health = Router::new()
            .route("/v1/health/{module}", get(module_health))
            .with_state(self.health.clone());
        let cluster_health = Router::new()
            .route("/v1/health", get(cluster_health))
            .with_state(self.clone());
        let mut router = Router::new()
            .route("/v1/status", get(status))
            .route("/v1/kv/{key}", get(read).put(write).delete(delete))
            .with_state(self.node.clone())
            .merge(health)
            .merge(cluster_health)
            .route_layer(middleware::from_fn_with_state(self.clone(), authorize));
        // Everything added from here on is accessible without the admin token.
        if self.with_ui {
            router = router.fallback(ui::serve);
        }
        Ok(axum::serve(listener, router).await?)
    }
}

async fn authorize(
    State(api): State<Arc<ApiModule>>,
    request: Request,
    next: Next,
) -> Result<Response, StatusCode> {
    let token = request
        .headers()
        .get(header::AUTHORIZATION)
        .and_then(|value| value.as_bytes().strip_prefix(b"Bearer "));
    match token {
        Some(token) if token.ct_eq(api.admin_token.as_bytes()).into() => {
            Ok(next.run(request).await)
        }
        _ => Err(StatusCode::UNAUTHORIZED),
    }
}

async fn status(State(node): State<Arc<Node>>) -> Json<Value> {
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
    State(health): State<NodeHealth>,
    Path(id): Path<String>,
) -> Result<(StatusCode, Json<ModuleHealth>), ApiError> {
    let module = (health.check_module(&id).await)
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
async fn read(State(node): State<Arc<Node>>, Path(key): Path<String>) -> Result<String, ApiError> {
    node.get(key)
        .await
        .map_err(|error| (StatusCode::INTERNAL_SERVER_ERROR, error.to_string()))?
        .ok_or((StatusCode::NOT_FOUND, "key not found".to_string()))
}

async fn write(
    State(node): State<Arc<Node>>,
    Path(key): Path<String>,
    value: String,
) -> Result<StatusCode, ApiError> {
    change(&node, Command::Set { key, value }).await
}

async fn delete(
    State(node): State<Arc<Node>>,
    Path(key): Path<String>,
) -> Result<StatusCode, ApiError> {
    change(&node, Command::Delete { key }).await
}

async fn change(node: &Node, command: Command) -> Result<StatusCode, ApiError> {
    match node.write(command).await {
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
