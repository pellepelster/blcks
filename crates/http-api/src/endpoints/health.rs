//! Endpoints for the state of the cluster and its nodes.

use std::sync::Arc;

use aide::transform::TransformOperation;
use axum::Json;
use axum::extract::State;
use axum::http::StatusCode;
use blcks_core::{HealthReport, ModuleHealth};
use blcks_module::HealthStatus;
use blcks_raft::{ClusterStatus, NodeStatus};
use schemars::JsonSchema;
use serde::Serialize;

use super::ApiError;
use crate::ApiState;
use crate::openapi::module_health_response;

const WORKS: &str = "Healthy or degraded.";
const UNAVAILABLE: &str = "Unavailable. Without content if the token can not be checked right now.";

pub(super) async fn status(State(api): State<Arc<ApiState>>) -> Json<ClusterStatus> {
    Json(api.node.status())
}

pub(super) fn describe_status(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    operation.summary("The cluster as this node sees it, without asking others")
}

#[derive(Serialize, JsonSchema)]
pub(super) struct ClusterHealth {
    /// The one of the node that answers, which also depends on the nodes that it can reach.
    status: HealthStatus,
    /// All nodes of the cluster, as the node that answers last heard of them.
    nodes: Vec<NodeStatus>,
}

pub(super) async fn cluster_health(
    State(api): State<Arc<ApiState>>,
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

pub(super) fn describe_cluster_health(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let summary = "The health of all nodes, as this node last heard of them";
    operation
        .summary(summary)
        .response_with::<200, Json<ClusterHealth>, _>(|response| response.description(WORKS))
        .response_with::<503, Json<ClusterHealth>, _>(|response| response.description(UNAVAILABLE))
}

pub(super) async fn module_health(
    api: Arc<ApiState>,
    key: String,
) -> Result<(StatusCode, Json<ModuleHealth>), ApiError> {
    let module = (api.health.check_module(&key).await)
        .ok_or((StatusCode::NOT_FOUND, "module not found".to_string()))?;
    Ok((status_code(module.health.status), Json(module)))
}

pub(super) fn describe_module_health<'a>(
    operation: TransformOperation<'a>,
    key: &str,
) -> TransformOperation<'a> {
    let operation = operation.summary("The health of the module on this node");
    let operation = module_health_response::<200>(operation, key, WORKS);
    module_health_response::<503>(operation, key, UNAVAILABLE)
}

fn status_code(status: HealthStatus) -> StatusCode {
    match status {
        HealthStatus::Healthy | HealthStatus::Degraded => StatusCode::OK,
        HealthStatus::Unavailable => StatusCode::SERVICE_UNAVAILABLE,
    }
}
