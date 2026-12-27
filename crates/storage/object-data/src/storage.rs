//! Stores every object in two encrypted files with a random name.
//!
//! - `<ID>.data`: the content
//! - `<ID>.meta`: the key of the object, and other metadata, see [`StoredMetadata`]
//!
//! These files are all that is needed to read the objects. The index only makes it faster to find
//! and list them, and is generated again if it is missing or damaged.
//!
//! An object exists as soon as its metadata file does. Files are never changed. What is left over
//! from a crash is cleaned up on the next start, see [`repair`].

use std::collections::BTreeMap;
use std::io::{self, ErrorKind};
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex, MutexGuard, OnceLock, PoisonError};
use std::time::SystemTime;

use blcks_core::storage::run_blocking;
use blcks_database_sqlite::EncryptedDatabase;
use blcks_encryption::envelope::{StorageKey, invalid_data};
use blcks_file_data::{DecryptingReader, EncryptedFiles};
use blcks_module::{BoxError, Progress};
use tokio::io::AsyncRead;
use uuid::Uuid;

use super::index::{IndexEntry, ObjectIndex};
use super::metadata::StoredMetadata;
use super::repair::{self, read_metadata};
use super::{
    Object, ObjectKey, ObjectList, ObjectMetadata, ObjectStorage, RotationError, RotationReport,
};

/// Has to be started before it can be used.
pub struct FilesystemObjectStorage(Arc<Inner>);

pub(super) struct Inner {
    /// Set once the storage was started.
    index: OnceLock<ObjectIndex>,
    index_path: PathBuf,
    pub(super) files: EncryptedFiles,
    changes: Mutex<Changes>,
}

/// Locked while an object is replaced or deleted, so that the files and the index match.
#[derive(Default)]
pub(super) struct Changes {
    /// The highest version of all objects. Every new one gets a higher version, also if there is no
    /// object with the same key, because files of a deleted one could still exist.
    pub(super) last_version: u64,
    /// Keys of objects that are not in the index anymore, but whose files could not be deleted yet.
    pub(super) not_deleted: Vec<(String, Uuid)>,
}

impl Inner {
    pub(super) fn lock_changes(&self) -> MutexGuard<'_, Changes> {
        self.changes.lock().unwrap_or_else(PoisonError::into_inner)
    }

    pub(super) fn index(&self) -> Result<&ObjectIndex, BoxError> {
        self.index
            .get()
            .ok_or_else(|| "the storage of local objects was not started".into())
    }

    /// Opens the index, and generates it again if it is missing or damaged. Also cleans up what is
    /// left over from a crash. If it is stopped, the next start does the rest.
    fn start(&self, progress: &Progress) -> Result<(), BoxError> {
        let mut changes = self.lock_changes();
        if self.index.get().is_some() {
            return Ok(());
        }
        progress.report("reading the index", 0, None)?;
        let storage_keys = self.files.keys();
        let found = self.files.list()?;
        let (index, entries) = match open_index(&self.index_path, &storage_keys) {
            Ok(opened) => opened,
            Err(error) => {
                if !found.is_empty() {
                    repair::check_secret(&self.files, &found)?;
                    println!("generating the index of the local objects again: {error}");
                }
                EncryptedDatabase::remove(&self.index_path)?;
                (
                    ObjectIndex::open(&self.index_path, &storage_keys)?,
                    BTreeMap::new(),
                )
            }
        };
        *changes = repair::update_index(&self.files, &index, entries, &found, progress)?;
        self.index.get_or_init(|| index);
        Ok(())
    }

    /// Deletes the files of an object, and those that could not be deleted before. Only fails if files
    /// with the same key are left, because then the object could come back.
    fn delete_files(
        &self,
        changes: &mut Changes,
        key: &ObjectKey,
        id: Option<Uuid>,
    ) -> io::Result<()> {
        let new = id.map(|id| (key.to_string(), id));
        changes.not_deleted.extend(new);
        let mut result = Ok(());
        changes.not_deleted.retain(|(other, id)| {
            let Err(error) = self.files.delete(*id) else {
                return false;
            };
            if other == key.as_str() {
                result = Err(error);
            }
            true
        });
        result
    }
}

impl FilesystemObjectStorage {
    /// Everything is stored in the directory at the path, which is created if it is missing. Fails if
    /// another process uses the same files.
    pub fn open(path: &Path, storage_key: &StorageKey) -> Result<Self, BoxError> {
        Self::open_with(path, std::slice::from_ref(storage_key))
    }

    pub fn exists(path: &Path) -> io::Result<bool> {
        EncryptedFiles::exists(&path.join("content"))
    }

    /// Several storage keys are needed if a rotation was interrupted. New files use the first one.
    pub fn open_with(path: &Path, storage_keys: &[StorageKey]) -> Result<Self, BoxError> {
        Ok(Self(Arc::new(Inner {
            index: OnceLock::new(),
            index_path: path.join("index.db"),
            files: EncryptedFiles::open(&path.join("content"), storage_keys)?,
            changes: Mutex::default(),
        })))
    }

    /// Prepares everything that is needed to use it, and repairs what is damaged. Has no further effect
    /// the second time.
    pub async fn start(&self, progress: Progress) -> Result<(), BoxError> {
        Ok((self.blocking(move |inner| inner.start(&progress))).await?)
    }

    /// Runs something that blocks.
    pub(super) async fn blocking<T: Send + 'static>(
        &self,
        action: impl FnOnce(&Inner) -> Result<T, BoxError> + Send + 'static,
    ) -> io::Result<T> {
        let inner = self.0.clone();
        run_blocking(move || action(&inner)).await
    }

    async fn find(&self, key: &ObjectKey) -> io::Result<Option<IndexEntry>> {
        let key = key.clone();
        self.blocking(move |inner| inner.index()?.get(&key)).await
    }

    async fn open_object(&self, key: &ObjectKey, id: Uuid) -> io::Result<Object<DecryptingReader>> {
        let read = self.blocking(move |inner| Ok(read_metadata(&inner.files, id)?));
        let (metadata, file_key) = read.await?;
        if metadata.key != key.as_str() {
            return Err(invalid_data("the metadata belongs to a different object"));
        }
        let files = &self.0.files;
        let content = files.read_content(file_key, metadata.size).await?;
        let metadata = IndexEntry::new(id, &metadata).metadata(key.clone());
        Ok(Object { metadata, content })
    }
}

/// Reads the whole index, to be sure that it is not damaged.
fn open_index(
    path: &Path,
    storage_keys: &[StorageKey],
) -> Result<(ObjectIndex, BTreeMap<String, IndexEntry>), BoxError> {
    if !EncryptedDatabase::exists(path)? {
        return Err("it is missing".into());
    }
    let index = ObjectIndex::open(path, storage_keys)?;
    let entries = index.all()?;
    Ok((index, entries))
}

impl ObjectStorage for FilesystemObjectStorage {
    type Content = DecryptingReader;

    async fn put_object(
        &self,
        key: &ObjectKey,
        content: impl AsyncRead + Send,
    ) -> io::Result<ObjectMetadata> {
        // The start deletes content without metadata, so it has to be finished before.
        self.0.index().map_err(io::Error::other)?;
        let content = self.0.files.write_content(content).await?;

        let key = key.clone();
        // Not interrupted if this is cancelled, so the files and the index always match.
        self.blocking(move |inner| {
            let mut changes = inner.lock_changes();
            let index = inner.index()?;
            let replaced = index.get(&key)?;
            changes.last_version += 1;
            let id = content.id();
            let metadata = StoredMetadata {
                key: key.to_string(),
                size: content.size(),
                last_modified: SystemTime::now(),
                version: changes.last_version,
            };
            let entry = IndexEntry::new(id, &metadata);
            let metadata = metadata.encode()?;
            let result = inner
                .files
                .write_metadata(&metadata, content)
                .map_err(BoxError::from)
                .and_then(|()| index.change([(key.as_str(), Some(entry.clone()))]));
            if let Err(error) = result {
                let _ = inner.delete_files(&mut changes, &key, Some(id));
                return Err(error);
            }
            // The new object is stored, also if this fails. It has a higher version, so the old one
            // is not used again.
            let replaced = replaced.map(|replaced| replaced.id);
            if let Err(error) = inner.delete_files(&mut changes, &key, replaced) {
                eprintln!("could not delete a replaced local object yet: {error}");
            }
            Ok(entry.metadata(key))
        })
        .await
    }

    async fn get_object(&self, key: &ObjectKey) -> io::Result<Option<Object<DecryptingReader>>> {
        let mut entry = self.find(key).await?;
        while let Some(current) = entry {
            match self.open_object(key, current.id).await {
                Ok(object) => return Ok(Some(object)),
                Err(error) if error.kind() == ErrorKind::NotFound => {
                    // Could have been replaced or deleted since it was looked up.
                    entry = self.find(key).await?;
                    if entry.as_ref() == Some(&current) {
                        return Err(invalid_data("a file of the object is missing"));
                    }
                }
                Err(error) => return Err(error),
            }
        }
        Ok(None)
    }

    async fn head_object(&self, key: &ObjectKey) -> io::Result<Option<ObjectMetadata>> {
        let entry = self.find(key).await?;
        Ok(entry.map(|entry| entry.metadata(key.clone())))
    }

    async fn delete_object(&self, key: &ObjectKey) -> io::Result<()> {
        let key = key.clone();
        self.blocking(move |inner| {
            let mut changes = inner.lock_changes();
            let entry = inner.index()?.get(&key)?;
            if entry.is_some() {
                // First, because an entry without a metadata file means that the file was lost.
                inner.index()?.change([(key.as_str(), None)])?;
            }
            // Also if there is no entry, because the files could be left from the last attempt.
            inner.delete_files(&mut changes, &key, entry.map(|entry| entry.id))?;
            Ok(())
        })
        .await
    }

    async fn list_objects(
        &self,
        prefix: &str,
        start_after: Option<&ObjectKey>,
        limit: usize,
    ) -> io::Result<ObjectList> {
        let prefix = prefix.to_string();
        let start_after = start_after.cloned();
        self.blocking(move |inner| inner.index()?.list(&prefix, start_after.as_ref(), limit))
            .await
    }

    async fn rotate_storage_key(
        &self,
        new_storage_key: &StorageKey,
        progress: Progress,
    ) -> Result<RotationReport, RotationError> {
        self.rotate(new_storage_key.clone(), progress).await
    }
}

#[cfg(test)]
mod tests;
