//! Endpoints to log in.

mod model;

use std::net::SocketAddr;
use std::sync::Arc;
use std::time::Duration;

use aide::transform::TransformOperation;
use axum::Json;
use axum::extract::State;
use axum::http::{StatusCode, header};
use axum::response::{IntoResponse, Response};
use blcks_authentication::{LoginError, LoginFailure, LoginProgress};
use blcks_base::seconds_since_1970;
use serde::Serialize;

pub(super) use self::model::TokenResponse;
use self::model::{
    AppLoginRequest, LoginRequest, LoginResponse, LoginResultResponse, LoginStepResponse,
};
use crate::ApiState;
use crate::constants::LOGIN_UNAVAILABLE;
use crate::texts;
use blcks_endpoint::Failure;
use blcks_endpoint::openapi::{error, json_errors};

/// All ways to log in.
pub(super) async fn list(State(api): State<Arc<ApiState>>) -> Json<Vec<LoginResponse>> {
    let logins = api.authenticator.offered().await;
    Json(logins.into_iter().map(LoginResponse::from).collect())
}

pub(super) fn describe_list(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    operation
        .summary("All ways to log in")
        .response_with::<200, Json<Vec<LoginResponse>>, _>(|response| {
            response.description(
                "In the order in which they should be offered, without those that are turned off.",
            )
        })
}

/// Tells what is needed to log in.
pub(super) async fn begin(
    api: Arc<ApiState>,
    id: String,
) -> Result<Json<LoginStepResponse>, Failure> {
    let step = api.authenticator.begin_login(&id).await;
    Ok(Json(step.map_err(failed)?.into()))
}

pub(super) fn describe_begin(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let operation = operation.summary("What is needed to log in");
    error::<503>(operation, LOGIN_UNAVAILABLE)
}

/// Has a secret, so nobody must keep a copy.
pub(super) fn not_stored(content: impl Serialize) -> Response {
    let headers = [(header::CACHE_CONTROL, "no-store")];
    (headers, Json(content)).into_response()
}

/// Returns a new token, or what is still needed.
pub(super) async fn complete(
    api: Arc<ApiState>,
    id: String,
    client: SocketAddr,
    answer: LoginRequest,
) -> Result<Response, Failure> {
    let progress = (api
        .authenticator
        .complete_login(&id, client.ip(), answer.into())
        .await)
        .map_err(failed)?;
    let token;
    let content = match progress {
        LoginProgress::Finished(finished) => {
            token = finished;
            LoginResultResponse::Finished(TokenResponse::of(&token))
        }
        LoginProgress::Next(step) => LoginResultResponse::Next(step.into()),
    };
    Ok(not_stored(content))
}

pub(super) fn describe_complete(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let mut operation = operation
        .summary("Logs in with the values of all fields, by their names")
        .response_with::<200, Json<LoginResultResponse<'_>>, _>(|response| {
            response.description("The token, or the next step if something is still needed.")
        });
    operation = json_errors(operation, "does not have texts by their names.");
    operation = error::<401>(operation, "The answer is wrong or incomplete.");
    operation = error::<429>(
        operation,
        "Too many logins failed. The header `Retry-After` has the seconds to wait.",
    );
    error::<503>(operation, LOGIN_UNAVAILABLE)
}

/// Returns the token of a new session, which does not expire (SECURITY-1).
pub(super) async fn log_in_app(
    State(api): State<Arc<ApiState>>,
    Json(login): Json<AppLoginRequest>,
) -> Result<Response, Failure> {
    let failed = |error| match error {
        LoginError::Rejected => Failure::new(StatusCode::UNAUTHORIZED, &texts::APP_CODE_REJECTED),
        LoginError::Unavailable => Failure::unavailable(),
    };
    let token = api
        .app_codes
        .redeem(&login.code, seconds_since_1970())
        .await;
    let token = token.map_err(|error| {
        eprintln!("could not check the code of an app: {error}");
        failed(LoginError::Unavailable)
    })?;
    let token = token.ok_or_else(|| failed(LoginError::Rejected))?;
    // Fails if the session of who created the code has ended since.
    let token = api.authenticator.start_app_session(&token).await;
    let token = token.map_err(failed)?;
    Ok(not_stored(TokenResponse::of(&token)))
}

pub(super) fn describe_log_in_app(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let mut operation = operation
        .summary("Logs in an app with the code that a user shows to it")
        .response_with::<200, Json<TokenResponse<'_>>, _>(|response| {
            response.description("Its token only has the rights of a user, and does not expire.")
        });
    operation = json_errors(operation, "does not have a code.");
    operation = error::<401>(
        operation,
        "The code is wrong, has expired or was already used.",
    );
    error::<503>(operation, LOGIN_UNAVAILABLE)
}

fn failed(failure: LoginFailure) -> Failure {
    match failure {
        LoginFailure::Unknown => Failure::not_found(),
        LoginFailure::TooManyFailures { retry_after } => {
            // Rounded up, because it would still be too early otherwise.
            let seconds = (retry_after + Duration::from_millis(999)).as_secs();
            let status = StatusCode::TOO_MANY_REQUESTS;
            Failure::new(status, &texts::TOO_MANY_LOGINS).retry_after(seconds)
        }
        LoginFailure::Failed(LoginError::Rejected) => {
            Failure::new(StatusCode::UNAUTHORIZED, &texts::LOGIN_REJECTED)
        }
        LoginFailure::Failed(LoginError::Unavailable) => Failure::unavailable(),
    }
}

#[cfg(test)]
mod tests {
    use blcks_authentication::{LoginAnswer, LoginField, LoginStep};
    use serde_json::json;

    use super::*;

    #[test]
    fn api_10_the_json_does_not_depend_on_the_types_of_the_logins() {
        let step = LoginStep::form(vec![LoginField {
            name: "password".to_string(),
            label: "Password".to_string(),
            secret: true,
        }]);
        let fields = json!([{ "name": "password", "label": "Password", "secret": true }]);
        let expected = json!({ "type": "form", "message": null, "fields": fields, "state": null });
        let step = LoginStepResponse::from(step);
        assert_eq!(json!(step), expected);
        assert_eq!(json!(LoginResultResponse::Next(step)), expected);

        let answer: LoginRequest = serde_json::from_value(json!({ "password": "a" })).unwrap();
        assert_eq!(LoginAnswer::from(answer).get("password"), Some("a"));
    }
}
