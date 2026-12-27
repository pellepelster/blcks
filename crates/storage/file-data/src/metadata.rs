//! The metadata of a file, stored next to its content.
//!
//! It starts with the data key of the file, encrypted with a key derived from the secret. The rest
//! is encrypted with the data key (DATA-2). Nothing else is in there, so it can not be told apart
//! from random bytes. Together with the secret it is enough to read the content.

use std::io;

use blcks_encryption::Key;
use blcks_encryption::envelope::{
    SEALED_KEY, StorageKey, cipher, invalid_data, open_data_key, open_sealed, seal, seal_data_key,
};
use uuid::Uuid;
use zeroize::Zeroizing;

/// The ID is part of the encryption, so that the metadata can not be used for another file.
pub(crate) fn encrypt(
    id: Uuid,
    metadata: &[u8],
    data_key: &Key,
    key: &StorageKey,
) -> io::Result<Vec<u8>> {
    let sealed_key = seal_data_key(data_key, key, &context(id))?;
    let mut metadata = Zeroizing::new(metadata.to_vec());
    // The content is encrypted with the same key, but its nonces are not random, so they are never
    // the same.
    let (nonce, tag) = seal(&cipher(data_key), &context(id), &mut metadata)?;
    Ok([&sealed_key[..], &nonce, &metadata, &tag].concat())
}

/// The metadata is erased from memory when it is dropped.
pub(crate) fn decrypt(
    id: Uuid,
    file: Vec<u8>,
    keys: &[StorageKey],
) -> io::Result<(Zeroizing<Vec<u8>>, Key)> {
    // Decrypted in place.
    let mut file = Zeroizing::new(file);
    let (sealed_key, metadata) = file
        .split_first_chunk_mut::<SEALED_KEY>()
        .ok_or_else(unreadable)?;
    let (data_key, _) = open_data_key(sealed_key, keys, &context(id)).ok_or_else(unreadable)?;
    let metadata =
        open_sealed(&cipher(&data_key), &context(id), metadata).ok_or_else(unreadable)?;
    Ok((Zeroizing::new(metadata.to_vec()), data_key))
}

/// Encrypts the data key with the first key, the others are only used to decrypt it. Returns the new
/// content of the file, or `None` if the first key was already used.
pub(crate) fn change_key(
    id: Uuid,
    mut file: Vec<u8>,
    keys: &[StorageKey],
) -> io::Result<Option<Vec<u8>>> {
    let sealed_key = file
        .first_chunk_mut::<SEALED_KEY>()
        .ok_or_else(unreadable)?;
    let (data_key, used) = open_data_key(sealed_key, keys, &context(id)).ok_or_else(unreadable)?;
    if used == 0 {
        return Ok(None);
    }
    *sealed_key = seal_data_key(&data_key, &keys[0], &context(id))?;
    Ok(Some(file))
}

fn context(id: Uuid) -> Vec<u8> {
    [&b"blcks/file"[..], id.as_bytes()].concat()
}

fn unreadable() -> io::Error {
    invalid_data(
        "the metadata of the file is encrypted with a different secret, is corrupted, or was modified",
    )
}
