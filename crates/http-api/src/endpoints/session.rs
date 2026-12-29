//! Endpoints for the own session of everybody who is logged in.

use std::sync::Arc;

use aide::transform::TransformOperation;
use axum::extract::State;
use axum::http::{HeaderMap, StatusCode, header};
use axum::response::{IntoResponse, Response};
use axum::{Extension, Json};
use blcks_authentication::{LoginError, Principal, Role};
use schemars::JsonSchema;
use serde::Serialize;

use super::login::NewToken;
use crate::ApiState;
use crate::gate::token_of;
use crate::openapi::{empty, text};

#[derive(Serialize, JsonSchema)]
pub(super) struct Session {
    /// Who is logged in, e.g. an email address.
    name: String,
    role: Role,
    /// Whether several people can use the token. Then it has no own settings.
    shared: bool,
}

pub(super) async fn read(Extension(principal): Extension<Principal>) -> Json<Session> {
    Json(Session {
        name: principal.name,
        role: principal.role,
        shared: principal.shared,
    })
}

pub(super) fn describe_read(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    operation
        .summary("Who is logged in with this token")
        .response_with::<200, Json<Session>, _>(|response| {
            response.description("The role decides what else can be used.")
        })
}

const NO_APP_SESSION: &str = "This token can not start the session of an app.";

/// The session of an app does not expire (SESSION-1).
pub(super) async fn start_app(State(api): State<Arc<ApiState>>, headers: HeaderMap) -> Response {
    let token = token_of(&headers).unwrap_or_default();
    match api.authenticator.start_app_session(token).await {
        Ok(token) => {
            let headers = [(header::CACHE_CONTROL, "no-store")];
            (headers, Json(NewToken::of(&token))).into_response()
        }
        // The token itself was already accepted.
        Err(LoginError::Rejected) => (StatusCode::FORBIDDEN, NO_APP_SESSION).into_response(),
        Err(LoginError::Unavailable) => StatusCode::SERVICE_UNAVAILABLE.into_response(),
    }
}

pub(super) fn describe_start_app(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let summary = "Starts the session of an app for the same user, which does not expire";
    let operation = operation
        .summary(summary)
        .response_with::<200, Json<NewToken<'_>>, _>(|response| {
            response
                .description("Its token only has the rights of a user, also for an administrator.")
        });
    text::<403>(
        operation,
        "The token belongs to an app itself, or is one without a session, e.g. the admin token.",
    )
}

pub(super) async fn end(State(api): State<Arc<ApiState>>, headers: HeaderMap) -> StatusCode {
    if let Some(token) = token_of(&headers) {
        let ended = api.authenticator.end_session(token).await;
        if ended.is_err() {
            return StatusCode::SERVICE_UNAVAILABLE;
        }
    }
    StatusCode::NO_CONTENT
}

pub(super) fn describe_end(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let summary = "Logs out. A token without a session stays valid, e.g. the admin token, and so does the one of an app";
    empty::<204>(
        operation.summary(summary),
        "The token is not needed anymore.",
    )
}
