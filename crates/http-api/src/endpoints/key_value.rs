//! Endpoints to read and change key-value pairs.

use std::sync::Arc;

use aide::transform::TransformOperation;
use axum::extract::{Path, State};
use axum::http::StatusCode;
use blcks_module_settings::ModuleSettingsStore;
use blcks_raft::WriteError;

use crate::ApiState;
use crate::failure::Failure;
use crate::openapi::{empty, error, path_parameter, text, unexpected_error};
use crate::texts;

/// Reads the data of this node, which can lag behind the leader.
pub(super) async fn read(
    State(api): State<Arc<ApiState>>,
    Path(key): Path<String>,
) -> Result<String, Failure> {
    check(&key)?;
    api.key_value
        .get(key)
        .await
        .map_err(Failure::unexpected)?
        .ok_or_else(Failure::not_found)
}

pub(super) fn describe_read(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let summary = "The value of a key. It can be older than the one of other nodes";
    let mut operation = with_key(operation.summary(summary));
    operation = text::<200>(operation, "The value.");
    error::<404>(operation, "There is no such key.")
}

pub(super) async fn write(
    State(api): State<Arc<ApiState>>,
    Path(key): Path<String>,
    value: String,
) -> Result<StatusCode, Failure> {
    check(&key)?;
    changed(api.key_value.set(key, value).await)
}

pub(super) fn describe_write(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let mut operation = operation.summary("Sets the value of a key on all nodes");
    operation = error::<413>(operation, "The value is too large.");
    changes(operation)
}

pub(super) async fn delete(
    State(api): State<Arc<ApiState>>,
    Path(key): Path<String>,
) -> Result<StatusCode, Failure> {
    check(&key)?;
    changed(api.key_value.delete(key).await)
}

pub(super) fn describe_delete(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let summary = "Deletes a key on all nodes. Also succeeds if there is no such key";
    changes(operation.summary(summary))
}

/// Otherwise secrets could be read, and settings changed without a check (MODULE-6).
fn check(key: &str) -> Result<(), Failure> {
    if ModuleSettingsStore::owns(key) {
        return Err(Failure::new(StatusCode::BAD_REQUEST, &texts::RESERVED_KEY));
    }
    Ok(())
}

fn with_key(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let description = "Encoded for URLs, e.g. `a%2Fb` for `a/b`.";
    let operation = path_parameter(operation, "key", description);
    let operation = error::<400>(
        operation,
        "The request is not valid UTF-8, or the key belongs to the settings.",
    );
    unexpected_error(operation)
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
    error::<504>(
        no_leader(operation),
        "The change was not confirmed in time. It can still be applied later.",
    )
}

pub(super) fn no_leader(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    error::<503>(
        operation,
        "There is no leader, so nothing was changed, or the token can not be checked right now.",
    )
}

fn changed(result: Result<(), WriteError>) -> Result<StatusCode, Failure> {
    match result {
        Ok(()) => Ok(StatusCode::NO_CONTENT),
        Err(error) => Err(not_written(&error)),
    }
}

pub(super) fn not_written(error: &WriteError) -> Failure {
    let (status, text) = match error {
        WriteError::NoLeader => (StatusCode::SERVICE_UNAVAILABLE, &texts::NO_LEADER),
        WriteError::Unconfirmed => (StatusCode::GATEWAY_TIMEOUT, &texts::NOT_CONFIRMED),
        WriteError::Changed => (StatusCode::CONFLICT, &texts::CHANGED_BY_OTHERS),
        WriteError::Failed(_) => return Failure::unexpected(error),
    };
    Failure::new(status, text)
}

#[cfg(test)]
mod tests {
    use axum::response::IntoResponse;

    use super::*;

    #[test]
    fn api_8_tells_why_a_change_was_not_confirmed() {
        for (error, expected) in [
            (WriteError::NoLeader, StatusCode::SERVICE_UNAVAILABLE),
            (WriteError::Unconfirmed, StatusCode::GATEWAY_TIMEOUT),
            (WriteError::Changed, StatusCode::CONFLICT),
            (
                WriteError::Failed("reason".to_string()),
                StatusCode::INTERNAL_SERVER_ERROR,
            ),
        ] {
            let failure = changed(Err(error)).unwrap_err();
            assert_eq!(failure.into_response().status(), expected);
        }
    }
}
