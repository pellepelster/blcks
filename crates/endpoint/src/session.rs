//! The session that a request belongs to, for an endpoint that answers for a long time.

use std::sync::Arc;

use async_trait::async_trait;

use crate::principal::Principal;

/// Checks the token of one request again.
#[async_trait]
pub trait SessionCheck: Send + Sync {
    /// `None` if the token is not accepted anymore, or can not be checked right now.
    async fn principal(&self) -> Option<Principal>;
}

/// Each request with an accepted token has one as an extension, next to its `Principal`.
#[derive(Clone)]
pub struct Session(Arc<dyn SessionCheck>);

impl Session {
    pub fn new(check: impl SessionCheck + 'static) -> Self {
        Self(Arc::new(check))
    }

    /// Who the token belongs to now. This can change after the request began.
    pub async fn principal(&self) -> Option<Principal> {
        self.0.principal().await
    }
}
