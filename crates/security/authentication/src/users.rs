//! What a login needs to know about the users of the cluster.

use async_trait::async_trait;
use blcks_module::BoxError;

/// So that a login does not depend on how the users are stored.
#[async_trait]
pub trait UserDirectory: Send + Sync + 'static {
    /// `None` if there is no user with this address, which has the form of `parse_address`. Called for
    /// each request, so it has to be fast.
    async fn find(&self, address: &str) -> Result<Option<KnownUser>, BoxError>;
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct KnownUser {
    pub id: String,
    /// A session is only valid as long as this is the same as at its start.
    pub sessions: String,
}
