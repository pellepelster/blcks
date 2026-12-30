//! The details of the health of the module (CODE-2).

use schemars::JsonSchema;
use serde::Serialize;

#[derive(Serialize, JsonSchema)]
pub(crate) struct OpenRouterDetails {
    /// Why the last request failed, null if there is no problem.
    pub(crate) error: Option<String>,
}
