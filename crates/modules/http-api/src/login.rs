//! Endpoints to log in.

use std::sync::Arc;
use std::time::Duration;

use axum::Json;
use axum::extract::{Path, State};
use axum::http::{StatusCode, header};
use axum::response::{IntoResponse, Response};
use blcks_authentication::{LoginAnswer, LoginError, LoginFailure, LoginInfo, LoginStep};
use serde_json::json;

use crate::ApiModule;
use crate::gate::unauthorized;

/// All ways to log in.
pub(crate) async fn list(State(api): State<Arc<ApiModule>>) -> Json<Vec<LoginInfo>> {
    Json(api.authenticator.list())
}

/// Tells what is needed to log in.
pub(crate) async fn begin(
    State(api): State<Arc<ApiModule>>,
    Path(id): Path<String>,
) -> Result<Json<LoginStep>, Response> {
    let step = api.authenticator.begin_login(&id).await;
    step.map(Json).map_err(failed)
}

/// Returns a new token.
pub(crate) async fn complete(
    State(api): State<Arc<ApiModule>>,
    Path(id): Path<String>,
    Json(answer): Json<LoginAnswer>,
) -> Result<Response, Response> {
    let token = api
        .authenticator
        .complete_login(&id, answer)
        .await
        .map_err(failed)?;
    let content = json!({
        "token": *token.value,
        "expires_in_seconds": token.expires_in.map(|duration| duration.as_secs()),
    });
    Ok(([(header::CACHE_CONTROL, "no-store")], Json(content)).into_response())
}

fn failed(failure: LoginFailure) -> Response {
    match failure {
        LoginFailure::Unknown => (StatusCode::NOT_FOUND, "login not found").into_response(),
        LoginFailure::TooManyFailures { retry_after } => {
            // Rounded up, because it would still be too early otherwise.
            let seconds = (retry_after + Duration::from_millis(999)).as_secs();
            let headers = [(header::RETRY_AFTER, seconds.to_string())];
            (StatusCode::TOO_MANY_REQUESTS, headers).into_response()
        }
        LoginFailure::Failed(LoginError::Rejected) => unauthorized(),
        LoginFailure::Failed(LoginError::Unavailable) => {
            StatusCode::SERVICE_UNAVAILABLE.into_response()
        }
    }
}
