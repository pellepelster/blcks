//! The endpoints of the cluster, and the errors of all endpoints that change the replicated data.

pub(crate) mod key_value;
mod model;

use std::sync::Arc;

use aide::transform::TransformOperation;
use axum::Json;
use axum::http::StatusCode;
use blcks_endpoint::Failure;
use blcks_endpoint::openapi::error;
use blcks_raft::{Node, WriteError};

use self::model::ClusterStatusResponse;
use crate::texts;

pub(crate) async fn status(node: Arc<Node>) -> Json<ClusterStatusResponse> {
    Json(node.status().into())
}

pub(crate) fn describe_status(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    operation.summary("The cluster as this node sees it, without asking others")
}

/// The errors of a change of the replicated data.
pub fn not_changed(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    error::<504>(
        no_leader(operation),
        "The change was not confirmed in time. It can still be applied later.",
    )
}

/// The error of a change without a leader.
pub fn no_leader(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    error::<503>(
        operation,
        "There is no leader, so nothing was changed, or the token can not be checked right now.",
    )
}

/// Why the replicated data was not changed.
pub fn not_written(error: &WriteError) -> Failure {
    let (status, text) = match error {
        WriteError::NoLeader => (StatusCode::SERVICE_UNAVAILABLE, &texts::NO_LEADER),
        WriteError::Unconfirmed => (StatusCode::GATEWAY_TIMEOUT, &texts::NOT_CONFIRMED),
        WriteError::Changed => (StatusCode::CONFLICT, &texts::CHANGED_BY_OTHERS),
        WriteError::Failed(_) => return Failure::unexpected(error),
    };
    Failure::new(status, text)
}
