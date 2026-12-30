//! The API types of the errors (API-13).

use blcks_problem::{Language, Problem, Severity};
use schemars::JsonSchema;
use serde::Serialize;

#[derive(Serialize, JsonSchema)]
pub(crate) struct ApiErrorResponse {
    /// At least one.
    errors: Vec<ApiErrorMessage>,
}

impl ApiErrorResponse {
    pub(super) fn new(problems: &[Problem], language: Language) -> Self {
        let errors = problems.iter();
        Self {
            errors: errors
                .map(|problem| ApiErrorMessage::new(problem, language))
                .collect(),
        }
    }
}

#[derive(Serialize, JsonSchema)]
pub(crate) struct ApiErrorMessage {
    /// Always the same for the same error, in all languages.
    code: &'static str,
    severity: SeverityResponse,
    /// For the user, in the language of the request.
    message: String,
    /// The name of the value in the request that is wrong, missing if there is no single one.
    #[serde(skip_serializing_if = "Option::is_none")]
    #[schemars(with = "String")]
    field: Option<String>,
}

impl ApiErrorMessage {
    pub(crate) fn new(problem: &Problem, language: Language) -> Self {
        Self {
            code: problem.code(),
            severity: problem.severity().into(),
            message: problem.message(language),
            field: problem.field().map(str::to_string),
        }
    }
}

#[derive(Serialize, JsonSchema)]
#[serde(rename_all = "lowercase")]
#[schemars(inline)]
enum SeverityResponse {
    Error,
    Warning,
}

impl From<Severity> for SeverityResponse {
    fn from(severity: Severity) -> Self {
        match severity {
            Severity::Error => Self::Error,
            Severity::Warning => Self::Warning,
        }
    }
}
