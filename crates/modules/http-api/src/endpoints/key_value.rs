//! Endpoints to read and change key-value pairs.

use std::sync::Arc;

use axum::extract::{Path, State};
use axum::http::StatusCode;
use blcks_raft::WriteError;

use super::ApiError;
use crate::ApiModule;

/// Reads the data of this node, which can lag behind the leader.
pub(super) async fn read(
    State(api): State<Arc<ApiModule>>,
    Path(key): Path<String>,
) -> Result<String, ApiError> {
    api.key_value
        .get(key)
        .await
        .map_err(|error| (StatusCode::INTERNAL_SERVER_ERROR, error.to_string()))?
        .ok_or((StatusCode::NOT_FOUND, "key not found".to_string()))
}

pub(super) async fn write(
    State(api): State<Arc<ApiModule>>,
    Path(key): Path<String>,
    value: String,
) -> Result<StatusCode, ApiError> {
    changed(api.key_value.set(key, value).await)
}

pub(super) async fn delete(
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

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn tells_why_a_change_was_not_confirmed() {
        for (error, expected) in [
            (WriteError::NoLeader, StatusCode::SERVICE_UNAVAILABLE),
            (WriteError::Unconfirmed, StatusCode::GATEWAY_TIMEOUT),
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
