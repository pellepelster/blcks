//! Endpoints for the own session of everybody who is logged in.

mod model;

use std::sync::Arc;

use aide::transform::TransformOperation;
use axum::extract::State;
use axum::http::{HeaderMap, StatusCode};
use axum::response::{IntoResponse, Response};
use axum::{Extension, Json};
use blcks_authentication::{LoginError, Principal};
use blcks_base::seconds_since_1970;

use self::model::{AppCodeResponse, AppCodeStatusResponse, SessionResponse};
use super::login::{TokenResponse, not_stored};
use crate::ApiState;
use crate::gate::token_of;
use crate::texts;
use blcks_endpoint::Failure;
use blcks_endpoint::openapi::{empty, error};
use blcks_module_session_authority::APP_CODE_DURATION;

pub(super) async fn read(Extension(principal): Extension<Principal>) -> Json<SessionResponse> {
    Json(principal.into())
}

pub(super) fn describe_read(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    operation
        .summary("Who is logged in with this token")
        .response_with::<200, Json<SessionResponse>, _>(|response| {
            response.description("The role decides what else can be used.")
        })
}

fn no_app_session() -> Response {
    Failure::new(StatusCode::FORBIDDEN, &texts::NO_APP_SESSION).into_response()
}

/// The session of an app does not expire (SECURITY-1).
pub(super) async fn start_app(State(api): State<Arc<ApiState>>, headers: HeaderMap) -> Response {
    let token = token_of(&headers).unwrap_or_default();
    match api.authenticator.start_app_session(token).await {
        Ok(token) => not_stored(TokenResponse::of(&token)),
        // The token itself was already accepted.
        Err(LoginError::Rejected) => no_app_session(),
        Err(LoginError::Unavailable) => Failure::unavailable().into_response(),
    }
}

pub(super) fn describe_start_app(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let summary = "Starts the session of an app for the same user, which does not expire";
    let operation = operation
        .summary(summary)
        .response_with::<200, Json<TokenResponse<'_>>, _>(|response| {
            response
                .description("Its token only has the rights of a user, also for an administrator.")
        });
    error::<403>(
        operation,
        "The token belongs to an app itself, or is one without a session, e.g. the admin token.",
    )
}

/// For an app on another device, which can not use the token of this session (SECURITY-1).
pub(super) async fn create_app_code(
    State(api): State<Arc<ApiState>>,
    Extension(principal): Extension<Principal>,
    headers: HeaderMap,
) -> Response {
    let token = token_of(&headers).unwrap_or_default();
    // This session is never used. It only tells whether the code would work.
    match api.authenticator.start_app_session(token).await {
        Ok(_) => {}
        Err(LoginError::Rejected) => {
            return no_app_session();
        }
        Err(LoginError::Unavailable) => return Failure::unavailable().into_response(),
    }
    match api
        .app_codes
        .create(&principal.id, token, seconds_since_1970())
        .await
    {
        Ok(code) => {
            let content = AppCodeResponse {
                code: &code,
                expires_in_seconds: APP_CODE_DURATION.as_secs(),
            };
            not_stored(content)
        }
        Err(error) => {
            eprintln!("could not store the code for an app: {error}");
            Failure::unavailable().into_response()
        }
    }
}

pub(super) fn describe_create_app_code(
    operation: TransformOperation<'_>,
) -> TransformOperation<'_> {
    let operation = operation
        .summary("Creates a code that an app can log in with once, on any node")
        .response_with::<200, Json<AppCodeResponse<'_>>, _>(|response| {
            response.description("The last code of this user does not work anymore.")
        });
    error::<403>(
        operation,
        "The token belongs to an app itself, or is one without a session, e.g. the admin token.",
    )
}

pub(super) async fn app_code_status(
    State(api): State<Arc<ApiState>>,
    Extension(principal): Extension<Principal>,
) -> Result<Json<AppCodeStatusResponse>, Failure> {
    let used = api
        .app_codes
        .is_used(&principal.id, seconds_since_1970())
        .await;
    let used = used.map_err(|error| {
        eprintln!("could not read the code for an app: {error}");
        Failure::unavailable()
    })?;
    let used = used.ok_or_else(Failure::not_found)?;
    Ok(Json(AppCodeStatusResponse { used }))
}

pub(super) fn describe_app_code_status(
    operation: TransformOperation<'_>,
) -> TransformOperation<'_> {
    let operation = operation
        .summary("Whether the last code of this user was used")
        .response_with::<200, Json<AppCodeStatusResponse>, _>(|response| {
            response.description("Only until the code would expire.")
        });
    error::<404>(operation, "This user has no code, or it has expired.")
}

pub(super) async fn end(
    State(api): State<Arc<ApiState>>,
    headers: HeaderMap,
) -> Result<StatusCode, Failure> {
    if let Some(token) = token_of(&headers) {
        let ended = api.authenticator.end_session(token).await;
        if ended.is_err() {
            return Err(Failure::unavailable());
        }
    }
    Ok(StatusCode::NO_CONTENT)
}

pub(super) fn describe_end(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let summary = "Logs out. A token without a session stays valid, e.g. the admin token, and so does the one of an app";
    empty::<204>(
        operation.summary(summary),
        "The token is not needed anymore.",
    )
}
