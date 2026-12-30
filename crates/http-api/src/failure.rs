//! The one form that all errors of the API have (API-1).

use std::fmt::Display;

use aide::OperationOutput;
use axum::body::Body;
use axum::extract::Request;
use axum::http::{HeaderMap, HeaderValue, StatusCode, header};
use axum::middleware::Next;
use axum::response::{IntoResponse, Response};
use blcks_problem::{Kind, Language, Problem, Severity, Text};
use schemars::JsonSchema;
use serde::Serialize;

use crate::texts;

/// Why a request failed. `describe_errors` writes the content in the language of the request.
#[derive(Debug)]
pub(crate) struct Failure {
    status: StatusCode,
    problems: Vec<Problem>,
    /// In seconds.
    retry_after: Option<u64>,
}

/// Goes with the response to `describe_errors`.
#[derive(Clone)]
struct Problems(Vec<Problem>);

impl Failure {
    pub(crate) fn new(status: StatusCode, problem: impl Into<Problem>) -> Self {
        Self::of_all(status, vec![problem.into()])
    }

    pub(crate) fn of_all(status: StatusCode, problems: Vec<Problem>) -> Self {
        Self {
            status,
            problems,
            retry_after: None,
        }
    }

    /// The status depends on the problems (API-8). A value that is not valid has to be changed first.
    pub(crate) fn of_values(problems: Vec<Problem>) -> Self {
        let has = |kind| {
            let mut errors = problems.iter();
            errors.any(|problem| problem.severity() == Severity::Error && problem.kind() == kind)
        };
        let status = if has(Kind::Invalid) {
            StatusCode::BAD_REQUEST
        } else if has(Kind::Conflict) {
            StatusCode::CONFLICT
        } else {
            StatusCode::BAD_GATEWAY
        };
        Self::of_all(status, problems)
    }

    /// Only the log has the reason (API-7).
    pub(crate) fn unexpected(error: impl Display) -> Self {
        eprintln!("a request failed: {error}");
        Self::new(StatusCode::INTERNAL_SERVER_ERROR, &texts::UNEXPECTED_ERROR)
    }

    pub(crate) fn unavailable() -> Self {
        Self::new(StatusCode::SERVICE_UNAVAILABLE, &texts::UNAVAILABLE)
    }

    pub(crate) fn not_found() -> Self {
        Self::new(StatusCode::NOT_FOUND, &texts::NOT_FOUND)
    }

    pub(crate) fn retry_after(mut self, seconds: u64) -> Self {
        self.retry_after = Some(seconds);
        self
    }
}

impl IntoResponse for Failure {
    fn into_response(self) -> Response {
        let mut response = self.status.into_response();
        response.extensions_mut().insert(Problems(self.problems));
        let headers = response.headers_mut();
        if self.status == StatusCode::UNAUTHORIZED {
            let scheme = HeaderValue::from_static("Bearer");
            headers.insert(header::WWW_AUTHENTICATE, scheme);
        }
        if let Some(seconds) = self.retry_after {
            headers.insert(header::RETRY_AFTER, seconds.into());
        }
        response
    }
}

/// Each endpoint describes its own errors.
impl OperationOutput for Failure {
    type Inner = Self;
}

#[derive(Serialize, JsonSchema)]
#[schemars(rename = "ApiErrorResponse")]
pub(crate) struct Errors {
    /// At least one.
    errors: Vec<ErrorMessage>,
}

#[derive(Serialize, JsonSchema)]
#[schemars(rename = "ApiErrorMessage")]
pub(crate) struct ErrorMessage {
    /// Always the same for the same error, in all languages.
    code: &'static str,
    severity: SeverityName,
    /// For the user, in the language of the request.
    message: String,
    /// The name of the value in the request that is wrong, missing if there is no single one.
    #[serde(skip_serializing_if = "Option::is_none")]
    #[schemars(with = "String")]
    field: Option<String>,
}

#[derive(Serialize, JsonSchema)]
#[serde(rename_all = "lowercase")]
#[schemars(inline)]
enum SeverityName {
    Error,
    Warning,
}

impl ErrorMessage {
    pub(crate) fn new(problem: &Problem, language: Language) -> Self {
        Self {
            code: problem.code(),
            severity: match problem.severity() {
                Severity::Error => SeverityName::Error,
                Severity::Warning => SeverityName::Warning,
            },
            message: problem.message(language),
            field: problem.field().map(str::to_string),
        }
    }
}

/// The one that the user prefers (API-4).
pub(crate) fn language_of(headers: &HeaderMap) -> Language {
    let values = headers.get_all(header::ACCEPT_LANGUAGE).iter();
    let values: Vec<_> = values.filter_map(|value| value.to_str().ok()).collect();
    Language::of(&values.join(","))
}

/// Gives the same form to all errors of the API (API-1), also to those that come from the libraries, whose
/// texts are not for users. Has to be around everything else.
pub(crate) async fn describe_errors(request: Request, next: Next) -> Response {
    let path = request.uri().path();
    let is_api = path == "/v1" || path.starts_with("/v1/");
    let language = language_of(request.headers());
    let mut response = next.run(request).await;
    let status = response.status();
    let is_error = status.is_client_error() || status.is_server_error();
    // Only the health answers with its own JSON.
    if !is_api || !is_error || is_json(&response) {
        return response;
    }
    let problems = match response.extensions_mut().remove::<Problems>() {
        Some(Problems(problems)) => problems,
        None => {
            let (status, text) = usual(status);
            *response.status_mut() = status;
            vec![text.into()]
        }
    };
    let problems = problems.iter();
    let errors = Errors {
        errors: problems
            .map(|problem| ErrorMessage::new(problem, language))
            .collect(),
    };
    let content = serde_json::to_vec(&errors).expect("it only contains texts");
    let headers = response.headers_mut();
    headers.remove(header::CONTENT_LENGTH);
    let json = HeaderValue::from_static("application/json");
    headers.insert(header::CONTENT_TYPE, json);
    *response.body_mut() = Body::from(content);
    response
}

fn is_json(response: &Response) -> bool {
    let content_type = response.headers().get(header::CONTENT_TYPE);
    content_type.is_some_and(|value| value.as_bytes().starts_with(b"application/json"))
}

/// What a status means that comes without a reason.
fn usual(status: StatusCode) -> (StatusCode, &'static Text) {
    let text = match status {
        StatusCode::UNAUTHORIZED => &texts::UNAUTHORIZED,
        StatusCode::FORBIDDEN => &texts::FORBIDDEN,
        StatusCode::NOT_FOUND => &texts::NOT_FOUND,
        StatusCode::METHOD_NOT_ALLOWED => &texts::METHOD_NOT_ALLOWED,
        StatusCode::PAYLOAD_TOO_LARGE => &texts::TOO_LARGE_REQUEST,
        StatusCode::UNSUPPORTED_MEDIA_TYPE => &texts::UNSUPPORTED_TYPE,
        StatusCode::TOO_MANY_REQUESTS => &texts::TOO_MANY_REQUESTS,
        StatusCode::SERVICE_UNAVAILABLE => &texts::UNAVAILABLE,
        // Also JSON without the expected values, for which axum has another status (API-8.1).
        _ if status.is_client_error() => {
            return (StatusCode::BAD_REQUEST, &texts::MALFORMED_REQUEST);
        }
        _ => &texts::UNEXPECTED_ERROR,
    };
    (status, text)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn api_8_the_status_depends_on_the_problems() {
        let conflict = || Problem::from(&texts::MODULE_OFF).of_kind(Kind::Conflict);
        let external = || Problem::from(&texts::UNAVAILABLE).of_kind(Kind::External);
        let invalid = || Problem::from(&texts::INVALID_SIZE);
        let warning = || Problem::warning(&texts::INVALID_SIZE);
        for (problems, expected) in [
            (vec![external(), conflict(), invalid()], 400),
            (vec![external(), conflict(), warning()], 409),
            (vec![external()], 502),
        ] {
            assert_eq!(Failure::of_values(problems).status, expected);
        }
    }
}
