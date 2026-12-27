//! The database of the cluster module. It contains the Raft log and the key-value pairs.

use std::io;

use blcks_encryption::envelope::StorageKey;
use blcks_module::{BoxError, ControllerDataDirectory, ModuleId};
use blcks_raft::Storage;

use crate::TYPE;

/// The name of the database.
const DATABASE: &str = "blcks";

pub fn open(directory: &ControllerDataDirectory, key: &StorageKey) -> Result<Storage, BoxError> {
    open_with(directory, std::slice::from_ref(key))
}

/// The first key is used for a new database, all others only to open an existing one.
pub fn open_with(
    directory: &ControllerDataDirectory,
    keys: &[StorageKey],
) -> Result<Storage, BoxError> {
    Storage::open(&directory.database(TYPE, ModuleId::DEFAULT, DATABASE), keys)
}

pub fn exists(directory: &ControllerDataDirectory) -> io::Result<bool> {
    Storage::exists(&directory.database(TYPE, ModuleId::DEFAULT, DATABASE))
}

#[cfg(test)]
mod tests {
    use blcks_encryption::Secret;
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
        assert!(
            root.path()
                .join("data/modules/cluster/default/blcks.db")
                .is_file()
        );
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
