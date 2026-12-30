//! Why something can not be done.

use std::io;

use blcks_module_openrouter::OpenRouterError;

use crate::texts::{self, Text};

#[derive(Debug, thiserror::Error)]
pub(crate) enum GroceryError {
    /// Also if it exists, but the user does not see it, or can not do this.
    #[error("it does not exist")]
    NotFound,
    /// Everything that is wrong with the values.
    #[error("the values are not valid: {0:?}")]
    Invalid(Vec<&'static Text>),
    /// The name is already used.
    #[error("the name is already used")]
    Exists(&'static Text),
    /// There are already as many as possible.
    #[error("there are too many")]
    Full(&'static Text),
    /// Only the owner can do this (LIST-2).
    #[error("only the owner can do this")]
    NotOwner,
    /// The values name something else that the user does not see.
    #[error("the values name something that does not exist")]
    Unknown(&'static Text),
    /// It is no photo.
    #[error("this type of file is not supported")]
    UnsupportedType,
    #[error("the photo is too large")]
    TooLarge,
    /// The disk is almost full.
    #[error("there is no room for more")]
    NoRoom(&'static Text),
    /// It works again after a moment.
    #[error("too many copies of photos are made at the same time")]
    Busy,
    /// The AI can not be used.
    #[error("the AI can not be used")]
    NoAi(&'static Text),
    #[error("too many photos of the user were read")]
    TooManyDiscoveries,
    #[error("the items could not be found: {0}")]
    NotDiscovered(OpenRouterError),
    #[error(transparent)]
    Failed(io::Error),
}

/// Why the AI could not find the items in a photo.
impl From<OpenRouterError> for GroceryError {
    fn from(error: OpenRouterError) -> Self {
        match error {
            OpenRouterError::Off => Self::NoAi(&texts::AI_OFF),
            OpenRouterError::NoKey => Self::NoAi(&texts::NO_API_KEY),
            error => Self::NotDiscovered(error),
        }
    }
}
