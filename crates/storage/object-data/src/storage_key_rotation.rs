//! Encrypts the data keys of all objects with a new storage key, one after another.

use std::io;

use blcks_core::storage::envelope::StorageKey;
use blcks_file_data::{EncryptedFiles, KeyChange, Part};
use blcks_module_api::Progress;
use uuid::Uuid;

use super::storage::FilesystemObjectStorage;

const STEP: &str = "changing the keys of objects";

/// All objects use the new storage key.
#[derive(Debug, Default)]
pub struct RotationReport {
    pub changed: usize,
    /// These already used the new storage key.
    pub unchanged: usize,
}

#[derive(Debug, thiserror::Error)]
pub enum RotationError {
    /// All other objects use the new storage key.
    #[error(
        "these files are damaged or encrypted with another secret, and were not changed: {}",
        .0.join(", ")
    )]
    Damaged(Vec<String>),
    /// Some objects still use the old storage key.
    #[error("interrupted, run it again to continue: {0}")]
    Interrupted(io::Error),
}

impl FilesystemObjectStorage {
    pub(super) async fn rotate(
        &self,
        new_storage_key: StorageKey,
        progress: Progress,
    ) -> Result<RotationReport, RotationError> {
        let interrupted = RotationError::Interrupted;
        let ids = self
            .start_rotation(new_storage_key.clone())
            .await
            .map_err(interrupted)?;

        let mut report = RotationReport::default();
        let mut damaged = Vec::new();
        for (done, id) in ids.iter().enumerate() {
            progress
                .report(STEP, done, ids.len())
                .map_err(|stopped| interrupted(io::Error::other(stopped)))?;
            match self.change_data_key_of(*id).await.map_err(interrupted)? {
                KeyChange::Changed => report.changed += 1,
                KeyChange::Unchanged => report.unchanged += 1,
                KeyChange::Gone => {}
                KeyChange::Damaged => {
                    damaged.push(EncryptedFiles::file_name(*id, Part::Metadata));
                }
            }
        }
        // Nothing is left that would be worth stopping.
        let _ = progress.report(STEP, ids.len(), ids.len());
        self.finish_rotation(new_storage_key)
            .await
            .map_err(interrupted)?;
        if damaged.is_empty() {
            Ok(report)
        } else {
            Err(RotationError::Damaged(damaged))
        }
    }

    /// Returns all objects that could still use the old storage key.
    async fn start_rotation(&self, key: StorageKey) -> io::Result<Vec<Uuid>> {
        self.blocking(move |inner| {
            // All files that are created after this use the new key.
            let _changes = inner.lock_changes();
            inner.files.use_key(&key);
            Ok(inner.files.list()?.metadata.into_iter().collect())
        })
        .await
    }

    async fn change_data_key_of(&self, id: Uuid) -> io::Result<KeyChange> {
        self.blocking(move |inner| {
            let _changes = inner.lock_changes();
            Ok(inner.files.change_key(id)?)
        })
        .await
    }

    async fn finish_rotation(&self, key: StorageKey) -> io::Result<()> {
        self.blocking(move |inner| {
            inner.files.sync()?;
            inner.index()?.change_storage_key(&inner.files.keys())?;
            inner.files.use_only_key(&key);
            Ok(())
        })
        .await
    }
}
