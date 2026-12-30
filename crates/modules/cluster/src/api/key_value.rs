//! Endpoints to read and change key-value pairs.

use aide::transform::TransformOperation;
use axum::http::StatusCode;
use blcks_endpoint::Failure;
use blcks_endpoint::openapi::{empty, error, path_parameter, text, unexpected_error};
use blcks_module::keys;
use blcks_raft::{KeyValueStore, WriteError};

use super::{not_changed, not_written};
use crate::texts;

/// Reads the data of this node, which can lag behind the leader.
pub(crate) async fn read(store: KeyValueStore, key: String) -> Result<String, Failure> {
    check(&key)?;
    store
        .get(key)
        .await
        .map_err(Failure::unexpected)?
        .ok_or_else(Failure::not_found)
}

pub(crate) fn describe_read(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let summary = "The value of a key. It can be older than the one of other nodes";
    let mut operation = with_key(operation.summary(summary));
    operation = text::<200>(operation, "The value.");
    error::<404>(operation, "There is no such key.")
}

pub(crate) async fn write(
    store: KeyValueStore,
    key: String,
    value: String,
) -> Result<StatusCode, Failure> {
    check(&key)?;
    changed(store.set(key, value).await)
}

pub(crate) fn describe_write(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let mut operation = operation.summary("Sets the value of a key on all nodes");
    operation = error::<413>(operation, "The value is too large.");
    changes(operation)
}

pub(crate) async fn delete(store: KeyValueStore, key: String) -> Result<StatusCode, Failure> {
    check(&key)?;
    changed(store.delete(key).await)
}

pub(crate) fn describe_delete(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let summary = "Deletes a key on all nodes. Also succeeds if there is no such key";
    changes(operation.summary(summary))
}

/// Otherwise secrets could be read, and settings changed without a check (MODULE-6).
fn check(key: &str) -> Result<(), Failure> {
    if keys::is_of_a_module(key) {
        return Err(Failure::new(StatusCode::BAD_REQUEST, &texts::RESERVED_KEY));
    }
    Ok(())
}

fn with_key(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let description = "Encoded for URLs, e.g. `a%2Fb` for `a/b`.";
    let operation = path_parameter(operation, "key", description);
    let operation = error::<400>(
        operation,
        "The request is not valid UTF-8, or the key belongs to a module.",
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

fn changed(result: Result<(), WriteError>) -> Result<StatusCode, Failure> {
    match result {
        Ok(()) => Ok(StatusCode::NO_CONTENT),
        Err(error) => Err(not_written(&error)),
    }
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
