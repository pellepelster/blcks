//! The file with the data key of a database, encrypted with a storage key (DATA-2).

use std::fs;
use std::io::{self, ErrorKind, Write};
use std::path::{Path, PathBuf};

use blcks_core::storage::private_files::{create_file, remove_file, replace_file, sync_parent};
use blcks_encryption::Key;
use blcks_encryption::envelope::{
    SEALED_KEY, StorageKey, invalid_data, open_data_key, seal_data_key,
};
use blcks_module::BoxError;

/// Prevents that the encrypted data key is used for something else.
const CONTEXT: &[u8] = b"blcks-database1";

/// All functions get the path of the database.
pub(crate) fn path_of(database: &Path) -> PathBuf {
    database.with_extension("key")
}

/// Where the key is until its database exists. So a database that was lost can be told apart from one
/// that was not created completely.
fn new_path_of(database: &Path) -> PathBuf {
    database.with_extension("new-key")
}

/// Creates a random data key for a new database, or returns the one from the last attempt.
pub(crate) fn create(path: &Path, keys: &[StorageKey]) -> Result<Key, BoxError> {
    let path = new_path_of(path);
    if path.try_exists()? {
        return Ok(read_file(&path, keys)?.0);
    }
    let data_key = Key::generate();
    let sealed = seal_data_key(&data_key, &keys[0], CONTEXT)?;
    create_file(&path, |mut file, _| Ok(file.write_all(&sealed)?))?;
    Ok(data_key)
}

/// Has to be called once the database exists. Has no further effect the second time.
pub(crate) fn finish_creation(path: &Path) -> io::Result<()> {
    let (new, path) = (new_path_of(path), path_of(path));
    if path.try_exists()? {
        return Ok(());
    }
    match fs::rename(new, &path) {
        // Reading it tells that it is missing, unless another process was faster.
        Err(error) if error.kind() == ErrorKind::NotFound => Ok(()),
        result => result.and_then(|()| sync_parent(&path)),
    }
}

pub(crate) fn remove(path: &Path) -> io::Result<()> {
    remove_file(&path_of(path))?;
    remove_file(&new_path_of(path))
}

/// Returns the data key, and the index of the key it is encrypted with.
pub(crate) fn read(path: &Path, keys: &[StorageKey]) -> io::Result<(Key, usize)> {
    read_file(&path_of(path), keys)
}

fn read_file(path: &Path, keys: &[StorageKey]) -> io::Result<(Key, usize)> {
    let sealed = match fs::read(path) {
        Err(error) if error.kind() == ErrorKind::NotFound => {
            return Err(invalid_data("the key file of the database is missing"));
        }
        sealed => sealed?,
    };
    let sealed: [u8; SEALED_KEY] =
        (sealed.try_into()).map_err(|_| invalid_data("the key file of the database is damaged"))?;
    open_data_key(&sealed, keys, CONTEXT)
        .ok_or_else(|| invalid_data("it is encrypted with a different secret, or was modified"))
}

/// Encrypts the data key with the first key, the others are only used to decrypt it. One of the keys
/// works at any time, also if this is interrupted. Must not be called for the same database at the
/// same time.
pub(crate) fn change_key(path: &Path, keys: &[StorageKey]) -> io::Result<()> {
    let (data_key, used) = read(path, keys)?;
    let path = path_of(path);
    if used != 0 {
        replace_file(&path, &seal_data_key(&data_key, &keys[0], CONTEXT)?)?;
    }
    // Also if it was changed already, because the power could have been lost before.
    sync_parent(&path)
}
