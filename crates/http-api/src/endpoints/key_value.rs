//! Endpoints to read and change key-value pairs.

use std::sync::Arc;

use aide::transform::TransformOperation;
use axum::extract::{Path, State};
use axum::http::StatusCode;
use blcks_module_settings::ModuleSettingsStore;
use blcks_raft::WriteError;

use super::ApiError;
use crate::ApiState;
use crate::openapi::{empty, path_parameter, text};

/// Reads the data of this node, which can lag behind the leader.
pub(super) async fn read(
    State(api): State<Arc<ApiState>>,
    Path(key): Path<String>,
) -> Result<String, ApiError> {
    check(&key)?;
    api.key_value
        .get(key)
        .await
        .map_err(|error| (StatusCode::INTERNAL_SERVER_ERROR, error.to_string()))?
        .ok_or((StatusCode::NOT_FOUND, "key not found".to_string()))
}

pub(super) fn describe_read(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let summary = "The value of a key. It can be older than the one of other nodes";
    let mut operation = with_key(operation.summary(summary));
    operation = text::<200>(operation, "The value.");
    text::<404>(operation, "There is no such key.")
}

pub(super) async fn write(
    State(api): State<Arc<ApiState>>,
    Path(key): Path<String>,
    value: String,
) -> Result<StatusCode, ApiError> {
    check(&key)?;
    changed(api.key_value.set(key, value).await)
}

pub(super) fn describe_write(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let mut operation = operation.summary("Sets the value of a key on all nodes");
    operation = text::<413>(operation, "The value is too large.");
    changes(operation)
}

pub(super) async fn delete(
    State(api): State<Arc<ApiState>>,
    Path(key): Path<String>,
) -> Result<StatusCode, ApiError> {
    check(&key)?;
    changed(api.key_value.delete(key).await)
}

pub(super) fn describe_delete(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let summary = "Deletes a key on all nodes. Also succeeds if there is no such key";
    changes(operation.summary(summary))
}

/// Otherwise secrets could be read, and settings changed without a check (MODULE-6).
fn check(key: &str) -> Result<(), ApiError> {
    if ModuleSettingsStore::owns(key) {
        let error = "the key belongs to the settings, which have their own endpoints";
        return Err((StatusCode::BAD_REQUEST, error.to_string()));
    }
    Ok(())
}

fn with_key(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let description = "Encoded for URLs, e.g. `a%2Fb` for `a/b`.";
    let operation = path_parameter(operation, "key", description);
    let operation = text::<400>(
        operation,
        "The request is not valid UTF-8, or the key belongs to the settings.",
    );
    text::<500>(operation, "The reason of an unexpected error.")
}

fn changes(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let mut operation = with_key(operation);
    operation = empty::<204>(
        operation,
        "A majority of the voting nodes has stored the change.",
    );
    not_changed(operation)
}

/// The errors of a change of the replicated data.
pub(super) fn not_changed(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    text::<504>(
        no_leader(operation),
        "The change was not confirmed in time. It can still be applied later.",
    )
}

pub(super) fn no_leader(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    text::<503>(
        operation,
        "There is no leader, so nothing was changed. Without content if the token can not be \
         checked right now.",
    )
}

fn changed(result: Result<(), WriteError>) -> Result<StatusCode, ApiError> {
    match result {
        Ok(()) => Ok(StatusCode::NO_CONTENT),
        Err(error) => Err(not_written(&error)),
    }
}

pub(super) fn not_written(error: &WriteError) -> ApiError {
    let status = match error {
        WriteError::NoLeader => StatusCode::SERVICE_UNAVAILABLE,
        WriteError::Unconfirmed => StatusCode::GATEWAY_TIMEOUT,
        WriteError::Changed => StatusCode::CONFLICT,
        WriteError::Failed(_) => StatusCode::INTERNAL_SERVER_ERROR,
    };
    (status, error.to_string())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn tells_why_a_change_was_not_confirmed() {
        for (error, expected) in [
            (WriteError::NoLeader, StatusCode::SERVICE_UNAVAILABLE),
            (WriteError::Unconfirmed, StatusCode::GATEWAY_TIMEOUT),
            (WriteError::Changed, StatusCode::CONFLICT),
            (
                WriteError::Failed("reason".to_string()),
                StatusCode::INTERNAL_SERVER_ERROR,
            ),
        ] {
            let text = error.to_string();
            assert_eq!(changed(Err(error)), Err((expected, text)));
        }
    }
}
