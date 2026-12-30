//! The details of the health of the module (CODE-2).

use schemars::JsonSchema;
use serde::Serialize;

#[derive(Serialize, JsonSchema)]
#[schemars(rename = "EmailDetails")]
pub(crate) struct Details {
    /// Why nobody can get a code now, null if there is no problem. The health of the mail server tells if the
    /// last email could not be sent.
    pub(crate) error: Option<String>,
}
