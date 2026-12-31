use std::io;

use crate::constants::TOKEN_VARIABLE;

#[derive(Debug, thiserror::Error)]
pub(crate) enum Error {
    /// What is wrong with the parameters, the environment or the input.
    #[error("{0}")]
    Input(String),
    #[error(
        "set {TOKEN_VARIABLE} to the admin token of the node, it is `admin_token` in the config file"
    )]
    NoToken,
    #[error("the node at {url} does not answer: {reason}")]
    NoAnswer { url: String, reason: String },
    /// The messages of the node.
    #[error("{0}")]
    Rejected(String),
    #[error("the answer of the node was not expected: {0}")]
    Unexpected(String),
    #[error("{0}")]
    Io(#[from] io::Error),
}

impl Error {
    pub(crate) fn input(message: impl Into<String>) -> Self {
        Self::Input(message.into())
    }
}
