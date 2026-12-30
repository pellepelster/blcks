//! Codes that logged-in users show to one of their apps, which gets its own session for it (SECURITY-1). They
//! work on all nodes, but only once.

use base64ct::{Base64UrlUnpadded, Encoding};
use blcks_encryption::envelope::{cipher, open_sealed, seal};
use blcks_encryption::{KEY, Key};
use blcks_module::{BoxError, ModuleId};
use blcks_module_cluster::{RaftClusterModule, TemporaryData, UserDataStore};
use zeroize::Zeroizing;

use crate::constants::{APP_CODE_DURATION, APP_CODES, TYPE};

/// Each user has at most one, so a new code replaces the last one. A code has the id of the user and a random
/// key. The token of the session that created it is stored, but encrypted with this key. So nobody can use it
/// who does not have the code. All times are in seconds since 1970.
pub struct AppCodes(UserDataStore);

impl AppCodes {
    pub fn new(cluster: &RaftClusterModule) -> Self {
        Self(cluster.user_data_of(TYPE, ModuleId::DEFAULT, APP_CODES))
    }

    /// Returns once a majority has stored it.
    pub async fn create(
        &self,
        user: &str,
        token: &[u8],
        now: u64,
    ) -> Result<Zeroizing<String>, BoxError> {
        let key = Key::generate();
        let mut content = token.to_vec();
        let (nonce, tag) = seal(&cipher(&key), user.as_bytes(), &mut content)?;
        let sealed = Base64UrlUnpadded::encode_string(&[&nonce[..], &content, &tag].concat());
        (self.0.set_temporary(user, sealed, now, APP_CODE_DURATION)).await?;
        let key = Zeroizing::new(Base64UrlUnpadded::encode_string(key.as_bytes()));
        Ok(format!("{user}.{}", *key).into())
    }

    /// Returns the token that created the code. `None` if it is wrong, has expired or was already used on
    /// any node, or if this node does not know it yet.
    pub async fn redeem(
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
    pub async fn is_used(&self, user: &str, now: u64) -> Result<Option<bool>, BoxError> {
        let code = self.0.get_temporary(user, now).await?;
        Ok(code.map(|code| code == TemporaryData::Used))
    }
}

#[cfg(test)]
mod tests {
    use blcks_module_cluster::testing;
    use blcks_raft::KeyValueStore;
    use tempfile::TempDir;

    use super::*;

    const NOW: u64 = 1_800_000_000;

    /// The codes as two nodes see them that have the same data.
    async fn start(directory: &TempDir) -> (AppCodes, AppCodes, KeyValueStore) {
        let (cluster, pairs) = testing::start(directory.path()).await;
        (AppCodes::new(&cluster), AppCodes::new(&cluster), pairs)
    }

    #[tokio::test]
    async fn security_1_a_code_works_once_on_all_nodes() {
        let directory = TempDir::new().unwrap();
        let (codes, other, _) = start(&directory).await;
        let code = codes.create("a", b"token of a", NOW).await.unwrap();
        let second = codes.create("b", b"token of b", NOW).await.unwrap();
        assert_eq!(code.len(), "a.".len() + 43);
        assert_eq!(other.is_used("a", NOW).await.unwrap(), Some(false));
        // The entry of one code with the key of another.
        let mixed = format!("{}{}", &code[..2], &second[2..]);
        for wrong in [
            "",
            "a",
            "!",
            &code[..44],
            &code[2..],
            &format!("{}AAAA", *code),
            &mixed,
        ] {
            assert!(codes.redeem(wrong, NOW).await.unwrap().is_none(), "{wrong}");
        }
        assert_eq!(codes.is_used("a", NOW).await.unwrap(), Some(false));

        // At the same time on both.
        let (first, last) = tokio::join!(codes.redeem(&code, NOW), other.redeem(&code, NOW));
        let tokens: Vec<_> = [first, last]
            .into_iter()
            .filter_map(Result::unwrap)
            .collect();
        assert_eq!(tokens.len(), 1);
        assert_eq!(tokens[0].as_slice(), b"token of a");
        assert!(codes.redeem(&code, NOW).await.unwrap().is_none());
        assert_eq!(other.is_used("a", NOW).await.unwrap(), Some(true));
        assert_eq!(codes.is_used("b", NOW).await.unwrap(), Some(false));
        assert_eq!(codes.is_used("c", NOW).await.unwrap(), None);
    }

    #[tokio::test]
    async fn a_code_expires_and_is_replaced_by_the_next_one() {
        let directory = TempDir::new().unwrap();
        let (codes, ..) = start(&directory).await;
        let first = codes.create("a", b"token of a", NOW).await.unwrap();
        let second = codes.create("a", b"token of a", NOW).await.unwrap();
        assert!(codes.redeem(&first, NOW).await.unwrap().is_none());
        let end = NOW + APP_CODE_DURATION.as_secs();
        assert_eq!(codes.is_used("a", end - 1).await.unwrap(), Some(false));
        assert_eq!(codes.is_used("a", end).await.unwrap(), None);
        assert!(codes.redeem(&second, end).await.unwrap().is_none());
    }

    #[tokio::test]
    async fn data_5_a_code_is_stored_below_its_user_without_a_readable_token() {
        let directory = TempDir::new().unwrap();
        let (codes, _, pairs) = start(&directory).await;
        let token = b"a-token-that-must-not-be-readable";
        let code = codes.create("a", token, NOW).await.unwrap();
        let key = "modules/session-authority/default/app-codes/a";
        let stored = pairs.get(key.to_string()).await.unwrap().unwrap();
        assert!(!stored.contains("readable"));
        assert!(!stored.contains(&Base64UrlUnpadded::encode_string(token)));
        assert!(!stored.contains(&code[2..]));
        let token_of_code = codes.redeem(&code, NOW).await.unwrap().unwrap();
        assert_eq!(token_of_code.as_slice(), token);
    }
}
