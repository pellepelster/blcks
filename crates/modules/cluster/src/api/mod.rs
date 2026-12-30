//! The endpoints of the cluster, and the errors of all endpoints that change the replicated data.

mod key_value;
mod model;

use std::sync::Arc;

use aide::transform::TransformOperation;
use axum::Json;
use axum::extract::Path;
use axum::http::{Method, StatusCode};
use blcks_endpoint::openapi::error;
use blcks_endpoint::{Endpoint, Failure, Permission};
use blcks_raft::{KeyValueStore, Node, WriteError};

use self::model::ClusterStatusResponse;
use crate::texts;

pub(crate) fn endpoints(node: &Arc<Node>) -> Vec<Endpoint> {
    use Permission::{DataRead, DataWrite, HealthRead};
    use key_value::{delete, describe_delete, describe_read, describe_write, read, write};
    const KEY: &str = "/kv/{key}";
    let status = {
        let node = node.clone();
        async move || Json(ClusterStatusResponse::from(node.status()))
    };
    let first = KeyValueStore::new(node.clone());
    let (second, third) = (first.clone(), first.clone());
    let read = move |Path(key)| read(first, key);
    let write = move |Path(key), value: String| write(second, key, value);
    let delete = move |Path(key)| delete(third, key);
    vec![
        Endpoint::new(Method::GET, "/status", HealthRead, status, describe_status),
        Endpoint::new(Method::GET, KEY, DataRead, read, describe_read),
        Endpoint::new(Method::PUT, KEY, DataWrite, write, describe_write),
        Endpoint::new(Method::DELETE, KEY, DataWrite, delete, describe_delete),
    ]
}

fn describe_status(operation: TransformOperation<'_>) -> TransformOperation<'_> {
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
