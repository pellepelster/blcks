//! Envelope encryption (DATA-2): content is encrypted with a random data key, which is stored next to
//! it, encrypted with a key derived from the secret. So the content does not have to be encrypted
//! again to change the secret.

use std::io::{self, ErrorKind};
use std::sync::Arc;

use chacha20poly1305::aead::{AeadInOut, Generate};
use chacha20poly1305::{KeyInit, Tag, XChaCha20Poly1305, XNonce};
use hkdf::Hkdf;
use sha2::Sha256;
use zeroize::Zeroizing;

use crate::key::{KEY, Key};
use crate::secret::Secret;

pub const NONCE: usize = 24;
pub const TAG: usize = 16;
/// An encrypted data key with its nonce and tag.
pub const SEALED_KEY: usize = NONCE + KEY + TAG;

/// Encrypts the data keys, derived from the secret.
#[derive(Clone, PartialEq)]
pub struct StorageKey(Arc<Key>);

impl StorageKey {
    pub fn derive(secret: &Secret) -> Self {
        Self(Arc::new(Key::new(|key| {
            Hkdf::<Sha256>::new(Some(b"blcks/v1"), secret.as_bytes())
                .expand(b"storage-key", key)
                .expect("32 bytes is a valid HKDF-SHA256 output length");
        })))
    }
}

/// Contains a copy of the key, which is erased when it is dropped. So it is only created when it is
/// needed, instead of keeping it.
pub fn cipher(key: &Key) -> XChaCha20Poly1305 {
    XChaCha20Poly1305::new(key.as_bytes().into())
}

/// Encrypts a data key. The context has to be the same to decrypt it.
pub fn seal_data_key(
    data_key: &Key,
    key: &StorageKey,
    context: &[u8],
) -> io::Result<[u8; SEALED_KEY]> {
    let mut content = Zeroizing::new(*data_key.as_bytes());
    let (nonce, tag) = seal(&cipher(&key.0), context, &mut *content)?;
    let sealed = [&nonce[..], &*content, &tag].concat();
    Ok(sealed.try_into().expect("the length is constant"))
}

/// Returns the data key, and the index of the key it is encrypted with.
pub fn open_data_key(
    sealed: &[u8; SEALED_KEY],
    keys: &[StorageKey],
    context: &[u8],
) -> Option<(Key, usize)> {
    keys.iter().enumerate().find_map(|(index, key)| {
        let mut sealed = Zeroizing::new(*sealed);
        let data_key = open_sealed(&cipher(&key.0), context, &mut *sealed)?;
        Some((Key::new(|key| key.copy_from_slice(data_key)), index))
    })
}

/// Encrypts in place. Nonces are long enough to be chosen randomly.
pub fn seal(
    cipher: &XChaCha20Poly1305,
    context: &[u8],
    content: &mut [u8],
) -> io::Result<(XNonce, Tag)> {
    let nonce = XNonce::generate();
    let tag = cipher
        .encrypt_inout_detached(&nonce, context, content.into())
        .map_err(|_| io::Error::other("encryption failed"))?;
    Ok((nonce, tag))
}

/// Decrypts nonce, content and tag in place, and returns the content if it is authentic.
pub fn open_sealed<'a>(
    cipher: &XChaCha20Poly1305,
    context: &[u8],
    sealed: &'a mut [u8],
) -> Option<&'a mut [u8]> {
    let (nonce, rest) = sealed.split_first_chunk_mut::<NONCE>()?;
    let (content, tag) = rest.split_last_chunk_mut::<TAG>()?;
    let (nonce, tag) = (XNonce::from(*nonce), Tag::from(*tag));
    cipher
        .decrypt_inout_detached(&nonce, context, (&mut *content).into(), &tag)
        .ok()?;
    Some(content)
}

pub fn invalid_data(message: &str) -> io::Error {
    io::Error::new(ErrorKind::InvalidData, message)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn storage_key(secret: &str) -> StorageKey {
        StorageKey::derive(&Secret::new(secret.repeat(2)).unwrap())
    }

    #[test]
    fn data_keys_need_the_same_key_and_context() {
        let keys = ["0123456789abcdef", "fedcba9876543210"].map(storage_key);
        let data_key = Key::generate();
        let sealed = seal_data_key(&data_key, &keys[1], b"context").unwrap();
        assert!(!sealed.windows(KEY).any(|part| part == data_key.as_bytes()));

        let (opened, index) = open_data_key(&sealed, &keys, b"context").unwrap();
        assert!(opened == data_key);
        assert_eq!(index, 1);
        assert!(open_data_key(&sealed, &keys[..1], b"context").is_none());
        assert!(open_data_key(&sealed, &keys, b"other").is_none());
        for index in 0..sealed.len() {
            let mut changed = sealed;
            changed[index] ^= 1;
            assert!(open_data_key(&changed, &keys, b"context").is_none());
        }
    }

    #[test]
    fn content_is_encrypted_differently_every_time() {
        let key = Key::generate();
        let [first, second] = [(); 2].map(|()| {
            let mut content = *b"content";
            let (nonce, tag) = seal(&cipher(&key), b"", &mut content).unwrap();
            [&nonce[..], &content, &tag].concat()
        });
        assert_ne!(first, second);
        for mut sealed in [first, second] {
            assert_eq!(
                open_sealed(&cipher(&key), b"", &mut sealed).unwrap(),
                b"content"
            );
        }
        assert!(open_sealed(&cipher(&key), b"", &mut [0; NONCE + TAG - 1]).is_none());
    }
}
