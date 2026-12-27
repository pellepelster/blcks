//! The database of the cluster module. It contains the Raft log and the key-value pairs.

use std::io;

use blcks_encryption::envelope::StorageKey;
use blcks_key_value::KeyValueState;
use blcks_module::{BoxError, ControllerDataDirectory};
use blcks_raft::Storage;

use crate::ID;

/// The name of the database.
const DATABASE: &str = "blcks";

/// Has to be increased whenever the format of anything in the database changes: the tables of Raft and
/// of the key-value pairs, and the JSON that they contain.
const VERSION: i32 = 1;

pub fn open(directory: &ControllerDataDirectory, key: &StorageKey) -> Result<Storage, BoxError> {
    open_with(directory, std::slice::from_ref(key))
}

/// The first key is used for a new database, all others only to open an existing one.
pub fn open_with(
    directory: &ControllerDataDirectory,
    keys: &[StorageKey],
) -> Result<Storage, BoxError> {
    let path = directory.database(ID, DATABASE);
    Storage::open(&path, keys, VERSION, KeyValueState)
}

pub fn exists(directory: &ControllerDataDirectory) -> io::Result<bool> {
    Storage::exists(&directory.database(ID, DATABASE))
}

#[cfg(test)]
mod tests {
    use blcks_encryption::secret::Secret;
    use tempfile::TempDir;

    use super::*;

    fn key() -> StorageKey {
        StorageKey::derive(&Secret::new("0123456789abcdef".repeat(2)).unwrap())
    }

    #[tokio::test]
    async fn module_4_uses_the_directory_of_the_module() {
        let root = TempDir::new().unwrap();
        let directory = ControllerDataDirectory::new(root.path().join("data"));
        assert!(!exists(&directory).unwrap());
        let storage = open(&directory, &key()).unwrap();
        assert!(exists(&directory).unwrap());
        assert!(root.path().join("data/modules/cluster/blcks.db").is_file());
        let files: Vec<_> = std::fs::read_dir(root.path().join("data"))
            .unwrap()
            .map(|entry| entry.unwrap().file_name())
            .collect();
        assert_eq!(files, ["modules"]);
        let id = storage.raft_id().await.unwrap();

        let new = StorageKey::derive(&Secret::new("fedcba9876543210".repeat(2)).unwrap());
        let keys = [new.clone(), key()];
        storage.change_storage_key(&keys).await.unwrap();
        assert_eq!(storage.raft_id().await.unwrap(), id);
        drop(storage);
        assert!(open(&directory, &key()).is_err());
        let storage = open(&directory, &new).unwrap();
        assert_eq!(storage.raft_id().await.unwrap(), id);
    }
}
