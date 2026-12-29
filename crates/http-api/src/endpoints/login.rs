//! Endpoints to log in.

use std::net::SocketAddr;
use std::sync::Arc;
use std::time::Duration;

use aide::transform::TransformOperation;
use axum::Json;
use axum::extract::State;
use axum::http::{StatusCode, header};
use axum::response::{IntoResponse, Response};
use blcks_authentication::{
    LoginAnswer, LoginError, LoginFailure, LoginInfo, LoginProgress, LoginStep, Token,
};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use zeroize::Zeroizing;

use crate::ApiState;
use crate::endpoints::session::now;
use crate::gate::unauthorized;
use crate::openapi::{empty, text};

const UNAVAILABLE: &str = "This login is not available right now.";

/// All ways to log in.
pub(super) async fn list(State(api): State<Arc<ApiState>>) -> Json<Vec<LoginInfo>> {
    Json(api.authenticator.list())
}

pub(super) fn describe_list(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    operation
        .summary("All ways to log in")
        .response_with::<200, Json<Vec<LoginInfo>>, _>(|response| {
            response.description("In the order in which they should be offered.")
        })
}

/// Tells what is needed to log in.
pub(super) async fn begin(api: Arc<ApiState>, id: String) -> Result<Json<LoginStep>, Response> {
    let step = api.authenticator.begin_login(&id).await;
    step.map(Json).map_err(failed)
}

pub(super) fn describe_begin(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let operation = operation.summary("What is needed to log in");
    empty::<503>(operation, UNAVAILABLE)
}

#[derive(Serialize, JsonSchema)]
pub(super) struct NewToken<'a> {
    /// Has to be sent with all other requests, as `Authorization: Bearer <token>`.
    token: &'a str,
    /// Null if it does not expire.
    expires_in_seconds: Option<u64>,
}

impl<'a> NewToken<'a> {
    pub(super) fn of(token: &'a Token) -> Self {
        Self {
            token: &token.value,
            expires_in_seconds: token.expires_in.map(|duration| duration.as_secs()),
        }
    }
}

#[derive(Serialize, JsonSchema)]
#[serde(untagged)]
enum LoginResult<'a> {
    Finished(NewToken<'a>),
    Next(LoginStep),
}

/// Returns a new token, or what is still needed.
pub(super) async fn complete(
    api: Arc<ApiState>,
    id: String,
    client: SocketAddr,
    answer: LoginAnswer,
) -> Result<Response, Response> {
    let progress = (api
        .authenticator
        .complete_login(&id, client.ip(), answer)
        .await)
        .map_err(failed)?;
    let token;
    let content = match progress {
        LoginProgress::Finished(finished) => {
            token = finished;
            LoginResult::Finished(NewToken::of(&token))
        }
        LoginProgress::Next(step) => LoginResult::Next(step),
    };
    Ok(([(header::CACHE_CONTROL, "no-store")], Json(content)).into_response())
}

pub(super) fn describe_complete(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let mut operation = operation
        .summary("Logs in with the values of all fields, by their names")
        .response_with::<200, Json<LoginResult<'_>>, _>(|response| {
            response.description("The token, or the next step if something is still needed.")
        });
    operation = text::<400>(operation, "The content is no JSON.");
    operation = empty::<401>(operation, "The answer is wrong or incomplete.");
    operation = text::<413>(operation, "The content is too large.");
    operation = text::<415>(operation, "The type of the content is not JSON.");
    operation = text::<422>(operation, "The JSON does not contain texts by their names.");
    operation = empty::<429>(
        operation,
        "Too many logins failed. The header `Retry-After` has the seconds to wait.",
    );
    empty::<503>(operation, UNAVAILABLE)
}

#[derive(Deserialize, JsonSchema)]
#[serde(deny_unknown_fields)]
pub(super) struct AppLogin {
    /// From `/v1/session/app/code`.
    #[schemars(with = "String")]
    code: Zeroizing<String>,
}

/// Returns the token of a new session, which does not expire (SESSION-1).
pub(super) async fn log_in_app(
    State(api): State<Arc<ApiState>>,
    Json(login): Json<AppLogin>,
) -> Result<Response, Response> {
    let failed = |error| failed(LoginFailure::Failed(error));
    let token = api.app_codes.redeem(&login.code, now()).await;
    let token = token.map_err(|error| {
        eprintln!("could not check the code of an app: {error}");
        failed(LoginError::Unavailable)
    })?;
    let token = token.ok_or_else(|| failed(LoginError::Rejected))?;
    // Fails if the session of who created the code has ended since.
    let token = api.authenticator.start_app_session(&token).await;
    let token = token.map_err(failed)?;
    let headers = [(header::CACHE_CONTROL, "no-store")];
    Ok((headers, Json(NewToken::of(&token))).into_response())
}

pub(super) fn describe_log_in_app(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let mut operation = operation
        .summary("Logs in an app with the code that a user shows to it")
        .response_with::<200, Json<NewToken<'_>>, _>(|response| {
            response.description("Its token only has the rights of a user, and does not expire.")
        });
    operation = text::<400>(operation, "The content is no JSON.");
    operation = empty::<401>(
        operation,
        "The code is wrong, has expired or was already used.",
    );
    operation = text::<413>(operation, "The content is too large.");
    operation = text::<415>(operation, "The type of the content is not JSON.");
    operation = text::<422>(operation, "The JSON does not contain a code.");
    empty::<503>(operation, UNAVAILABLE)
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
