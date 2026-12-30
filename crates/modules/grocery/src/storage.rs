//! All that the module stores: the database with the lists, and the photos.

use std::io;
use std::sync::Arc;

use blcks_core::storage::run_blocking;
use blcks_database_sqlite::EncryptedDatabase;
use blcks_encryption::envelope::StorageKey;
use blcks_module::{BoxError, ControllerDataDirectory, ModuleId, Progress};
use blcks_object_data::{ObjectStorage, RotationError, RotationReport};

use crate::GroceryModule;
use crate::constants::{DATABASE, MIGRATIONS};
use crate::photos::Photos;

/// All that the module stores.
pub struct GroceryStorage {
    pub(crate) database: Arc<EncryptedDatabase>,
    pub(crate) photos: Photos,
}

impl GroceryStorage {
    /// Creates it if it is missing. The first key is used for new files, all others only to open existing
    /// ones.
    pub fn open(
        directory: &ControllerDataDirectory,
        keys: &[StorageKey],
    ) -> Result<Self, BoxError> {
        let path = directory.database(GroceryModule::TYPE, ModuleId::DEFAULT, DATABASE);
        Ok(Self {
            database: Arc::new(EncryptedDatabase::open(&path, keys, MIGRATIONS)?),
            photos: Photos::open(directory, keys)?,
        })
    }

    /// Has to be called before it is used.
    pub async fn start(&self, progress: Progress) -> Result<(), BoxError> {
        self.photos.objects.start(progress).await
    }

    pub fn exists(directory: &ControllerDataDirectory) -> io::Result<bool> {
        let path = directory.database(GroceryModule::TYPE, ModuleId::DEFAULT, DATABASE);
        EncryptedDatabase::exists(&path)
    }

    /// Uses the new key from now on. It can be repeated. If only some photos are damaged, everything else
    /// is changed.
    pub async fn change_storage_key(
        &self,
        old: &StorageKey,
        new: &StorageKey,
        progress: Progress,
    ) -> Result<RotationReport, RotationError> {
        let result = self.photos.objects.rotate_storage_key(new, progress).await;
        if matches!(result, Err(RotationError::Interrupted(_))) {
            return result;
        }
        let (database, keys) = (self.database.clone(), [new.clone(), old.clone()]);
        let change = run_blocking(move || Ok(database.change_key(&keys)?));
        change.await.map_err(RotationError::Interrupted)?;
        result
    }
}
