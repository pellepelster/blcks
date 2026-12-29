//! Endpoints for the own session of everybody who is logged in.

use std::sync::Arc;

use aide::transform::TransformOperation;
use axum::extract::State;
use axum::http::{HeaderMap, StatusCode};
use axum::{Extension, Json};
use blcks_authentication::{Principal, Role};
use schemars::JsonSchema;
use serde::Serialize;

use crate::ApiState;
use crate::gate::token_of;
use crate::openapi::empty;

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
    let summary = "Logs out. A token without a session stays valid, e.g. the admin token";
    empty::<204>(
        operation.summary(summary),
        "The token is not needed anymore.",
    )
}
