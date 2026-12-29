//! The content of the photos and of their small copies. Who sees a photo is checked before.

use std::io::{self, ErrorKind};
use std::sync::Arc;
use std::thread::available_parallelism;
use std::time::UNIX_EPOCH;

use blcks_core::storage::run_blocking;
use blcks_encryption::envelope::StorageKey;
use blcks_file_data::DataDirectory;
use blcks_module::{BoxError, ControllerDataDirectory, ModuleId};
use blcks_object_data::{FilesystemObjectStorage, ObjectKey, ObjectStorage};
use tokio::io::{AsyncRead, AsyncReadExt};
use tokio::sync::{OwnedSemaphorePermit, Semaphore};
use uuid::Uuid;

use crate::images::{self, JPEG};
use crate::store::StoredPhoto;
use crate::{GroceryError, GroceryModule};

/// Contains the photos, next to the database.
const DIRECTORY: &str = "photos";

/// In bytes.
pub const MAX_PHOTO_SIZE: u64 = 10 * 1024 * 1024;
/// The longer side of the small copies in pixels.
const SIZES: [u32; 4] = [128, 256, THUMBNAIL_SIZE, 1024];
pub const THUMBNAIL_SIZE: u32 = 480;
/// So that the lists can still be changed when there are too many photos.
const MIN_FREE_SPACE: u64 = 256 * 1024 * 1024;
/// Copies that are made or waited for at the same time.
const MAX_WAITING: usize = 8;

const CONTENT: &str = "content";
/// Exists if no copies can be made, so that it is not tried again.
const NO_COPY: &str = "no-copy";

pub(crate) type Content = <FilesystemObjectStorage as ObjectStorage>::Content;

/// The content of a photo, or of a small copy.
pub struct PhotoContent {
    pub content_type: String,
    pub size: u64,
    pub content: Content,
}

pub(crate) struct Photos {
    pub(crate) objects: FilesystemObjectStorage,
    directory: DataDirectory,
    pub(crate) min_free_space: u64,
    /// Images are large in memory, so only some of them are read at the same time.
    readers: Arc<Semaphore>,
    pub(crate) waiting: Arc<Semaphore>,
}

fn key(object: &str, part: &str) -> ObjectKey {
    let key = format!("{object}/{part}").parse();
    key.expect("the keys are neither empty nor too long")
}

impl Photos {
    pub(crate) fn open(
        directory: &ControllerDataDirectory,
        keys: &[StorageKey],
    ) -> Result<Self, BoxError> {
        let path = directory.objects(GroceryModule::TYPE, ModuleId::DEFAULT, DIRECTORY);
        let processors = available_parallelism().map_or(1, usize::from);
        Ok(Self {
            objects: FilesystemObjectStorage::open_with(&path, keys)?,
            directory: DataDirectory::open(&path)?,
            min_free_space: MIN_FREE_SPACE,
            readers: Arc::new(Semaphore::new(processors)),
            waiting: Arc::new(Semaphore::new(MAX_WAITING)),
        })
    }

    /// Stores the content only if it is a photo. Nobody sees it before it is also in the database. If that
    /// never happens, `delete_unknown` deletes it.
    pub(crate) async fn add(
        &self,
        content: impl AsyncRead + Send,
    ) -> Result<StoredPhoto, GroceryError> {
        if self.directory.free_space().map_err(GroceryError::Failed)? < self.min_free_space {
            return Err(GroceryError::NoRoom);
        }
        let object = Uuid::new_v4().to_string();
        let content = content.take(MAX_PHOTO_SIZE + 1);
        let stored = self
            .objects
            .put_object(&key(&object, CONTENT), content)
            .await;
        let size = match stored {
            Ok(stored) => stored.size,
            Err(error) if error.kind() == ErrorKind::StorageFull => {
                return Err(GroceryError::NoRoom);
            }
            Err(error) => return Err(GroceryError::Failed(error)),
        };
        let content_type = if size > MAX_PHOTO_SIZE {
            Err(GroceryError::TooLarge)
        } else {
            self.check(&object).await
        };
        match content_type {
            Ok(content_type) => Ok(StoredPhoto {
                object,
                content_type: content_type.to_string(),
                size: size as i64,
            }),
            Err(error) => {
                self.delete(&object).await?;
                Err(error)
            }
        }
    }

    async fn check(&self, object: &str) -> Result<&'static str, GroceryError> {
        let reader = self.reader().await;
        let content = self.read(object).await?.ok_or(GroceryError::NotFound)?;
        let check = run_blocking(move || {
            let _reader = reader;
            Ok(images::check(&content))
        });
        let content_type = check.await.map_err(GroceryError::Failed)?;
        content_type.map_err(|error| GroceryError::Invalid(vec![error]))
    }

    async fn reader(&self) -> OwnedSemaphorePermit {
        let reader = self.readers.clone().acquire_owned().await;
        reader.expect("it is never closed")
    }

    /// The whole photo, which is not large.
    pub(crate) async fn read(&self, object: &str) -> Result<Option<Vec<u8>>, GroceryError> {
        let read = async {
            let Some(mut stored) = self.objects.get_object(&key(object, CONTENT)).await? else {
                return Ok(None);
            };
            let mut content = Vec::new();
            stored.content.read_to_end(&mut content).await?;
            Ok(Some(content))
        };
        read.await.map_err(GroceryError::Failed)
    }

    async fn get(
        &self,
        object: &str,
        part: &str,
        content_type: &str,
    ) -> Result<Option<PhotoContent>, GroceryError> {
        let stored = self.objects.get_object(&key(object, part)).await;
        let stored = stored.map_err(GroceryError::Failed)?;
        Ok(stored.map(|stored| PhotoContent {
            content_type: content_type.to_string(),
            size: stored.metadata.size,
            content: stored.content,
        }))
    }

    /// The smallest copy that has at least this size, or else the photo itself.
    pub(crate) async fn content(
        &self,
        photo: StoredPhoto,
        size: Option<u32>,
    ) -> Result<PhotoContent, GroceryError> {
        let object = &photo.object;
        let size = size.and_then(|asked| SIZES.into_iter().find(|size| *size >= asked));
        let Some(size) = size else {
            let content = self.get(object, CONTENT, &photo.content_type).await?;
            return content.ok_or(GroceryError::NotFound);
        };
        let part = size.to_string();
        if let Some(copy) = self.get(object, &part, JPEG).await? {
            return Ok(copy);
        }
        let failed = GroceryError::Failed;
        if (self
            .objects
            .head_object(&key(object, NO_COPY))
            .await
            .map_err(failed)?)
        .is_some()
        {
            return Err(GroceryError::NotFound);
        }
        let waiting = self.waiting.clone().try_acquire_owned();
        let waiting = waiting.map_err(|_| GroceryError::Busy)?;
        let reader = self.reader().await;
        // Another request could have made it in the meantime.
        if let Some(copy) = self.get(object, &part, JPEG).await? {
            return Ok(copy);
        }
        let content = self.read(object).await?.ok_or(GroceryError::NotFound)?;
        let scale = run_blocking(move || {
            // Also if the request ends before, because this continues.
            let _permits = (waiting, reader);
            Ok(images::scaled(&content, size))
        });
        let (part, copy) = match scale.await.map_err(failed)? {
            Some(copy) => (part.as_str(), copy),
            None => (NO_COPY, Vec::new()),
        };
        let new = key(object, part);
        let stored = self.objects.put_object(&new, copy.as_slice()).await;
        stored.map_err(failed)?;
        if part == NO_COPY {
            return Err(GroceryError::NotFound);
        }
        let copy = self.get(object, part, JPEG).await?;
        copy.ok_or(GroceryError::NotFound)
    }

    /// Also deletes the copies.
    pub(crate) async fn delete(&self, object: &str) -> Result<(), GroceryError> {
        let mut parts: Vec<_> = SIZES.iter().map(u32::to_string).collect();
        parts.extend([NO_COPY.to_string(), CONTENT.to_string()]);
        for part in parts {
            let deleted = self.objects.delete_object(&key(object, &part)).await;
            deleted.map_err(GroceryError::Failed)?;
        }
        Ok(())
    }

    /// Deletes what was stored before this time, and does not belong to one of these photos. This is left
    /// over if the node or a request ended too early.
    pub(crate) async fn delete_unknown(
        &self,
        known: impl Fn(&str) -> bool,
        before: i64,
    ) -> io::Result<()> {
        const PAGE: usize = 1000;
        let mut last: Option<ObjectKey> = None;
        loop {
            let page = self.objects.list_objects("", last.as_ref(), PAGE).await?;
            for stored in &page.objects {
                let modified = stored.last_modified.duration_since(UNIX_EPOCH);
                let modified = modified.map_or(0, |modified| modified.as_millis() as i64);
                let object = stored.key.as_str().split('/').next().unwrap_or_default();
                if modified < before && !known(object) {
                    self.objects.delete_object(&stored.key).await?;
                }
            }
            if !page.is_truncated {
                return Ok(());
            }
            last = page
                .objects
                .into_iter()
                .next_back()
                .map(|stored| stored.key);
        }
    }
}
