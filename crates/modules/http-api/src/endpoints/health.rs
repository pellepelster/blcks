//! Endpoints for the state of the cluster and its nodes.

use std::sync::Arc;

use axum::Json;
use axum::extract::{Path, State};
use axum::http::StatusCode;
use blcks_core::{HealthReport, ModuleHealth};
use blcks_module::HealthStatus;
use blcks_raft::NodeStatus;
use serde::Serialize;
use serde_json::Value;

use super::ApiError;
use crate::ApiModule;

pub(super) async fn status(State(api): State<Arc<ApiModule>>) -> Json<Value> {
    Json(api.node.status())
}

#[derive(Serialize)]
pub(super) struct ClusterHealth {
    /// The one of the node that answers, which also depends on the nodes that it can reach.
    status: HealthStatus,
    /// All nodes of the cluster, as the node that answers last heard of them.
    nodes: Vec<NodeStatus>,
}

pub(super) async fn cluster_health(
    State(api): State<Arc<ApiModule>>,
) -> (StatusCode, Json<ClusterHealth>) {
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

pub(super) async fn module_health(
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
