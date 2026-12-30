//! The details of the health of the module (CODE-2).

use schemars::JsonSchema;
use serde::Serialize;

#[derive(Serialize, JsonSchema)]
pub(crate) struct MailDetails {
    /// Why the last email could not be sent, or what is wrong with the settings. Null if there is no problem,
    /// or if no email was sent yet.
    pub(crate) error: Option<String>,
}
