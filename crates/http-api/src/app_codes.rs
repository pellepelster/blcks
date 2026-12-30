//! Codes that logged-in users show to one of their apps, which gets its own session for it (SECURITY-1). They
//! work on all nodes, but only once.

use std::time::Duration;

use base64ct::{Base64UrlUnpadded, Encoding};
use blcks_encryption::envelope::{cipher, open_sealed, seal};
use blcks_encryption::{KEY, Key};
use blcks_module::{BoxError, ModuleId};
use blcks_module_cluster::{RaftClusterModule, TemporaryData, UserDataStore};
use blcks_module_session_authority::SessionAuthorityModule;
use zeroize::Zeroizing;

/// Short, because everybody who sees a code can use it.
pub(crate) const CODE_DURATION: Duration = Duration::from_secs(2 * 60);

/// The name of the list (DATA-5).
const APP_CODES: &str = "app-codes";

/// Each user has at most one, so a new code replaces the last one. A code has the id of the user and a random
/// key. The token of the session that created it is stored, but encrypted with this key. So nobody can use it
/// who does not have the code. All times are in seconds since 1970.
pub(crate) struct AppCodes(UserDataStore);

impl AppCodes {
    pub(crate) fn new(cluster: &RaftClusterModule) -> Self {
        let module_type = SessionAuthorityModule::TYPE;
        Self(cluster.user_data_of(module_type, ModuleId::DEFAULT, APP_CODES))
    }

    /// Returns once a majority has stored it.
    pub(crate) async fn create(
        &self,
        user: &str,
        token: &[u8],
        now: u64,
    ) -> Result<Zeroizing<String>, BoxError> {
        let key = Key::generate();
        let mut content = token.to_vec();
        let (nonce, tag) = seal(&cipher(&key), user.as_bytes(), &mut content)?;
        let sealed = Base64UrlUnpadded::encode_string(&[&nonce[..], &content, &tag].concat());
        (self.0.set_temporary(user, sealed, now, CODE_DURATION)).await?;
        let key = Zeroizing::new(Base64UrlUnpadded::encode_string(key.as_bytes()));
        Ok(format!("{user}.{}", *key).into())
    }

    /// Returns the token that created the code. `None` if it is wrong, has expired or was already used on
    /// any node, or if this node does not know it yet.
    pub(crate) async fn redeem(
        &self,
        code: &str,
        now: u64,
    ) -> Result<Option<Zeroizing<Vec<u8>>>, BoxError> {
        let Some((user, key)) = code.split_once('.') else {
            return Ok(None);
        };
        let mut bytes = Zeroizing::new([0; KEY]);
        if !Base64UrlUnpadded::decode(key, &mut *bytes).is_ok_and(|key| key.len() == KEY) {
            return Ok(None);
        }
        let key = Key::new(|key| *key = *bytes);
        let open = |sealed: &str| {
            let mut sealed = Zeroizing::new(Base64UrlUnpadded::decode_vec(sealed).ok()?);
            let token = open_sealed(&cipher(&key), user.as_bytes(), &mut sealed)?;
            Some(Zeroizing::new(token.to_vec()))
        };
        Ok(self.0.use_once(user, now, open).await?)
    }

    /// Whether the last code of this user was used, as this node knows it. `None` if there is none, or it has
    /// expired.
    pub(crate) async fn is_used(&self, user: &str, now: u64) -> Result<Option<bool>, BoxError> {
        let code = self.0.get_temporary(user, now).await?;
        Ok(code.map(|code| code == TemporaryData::Used))
    }
}
