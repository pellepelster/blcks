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
use crate::texts::{self, Text};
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
    /// Photos that are being uploaded, and do not take up all of their space yet.
    pub(crate) uploads: Arc<()>,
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
            uploads: Arc::default(),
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
        let upload = self.uploads.clone();
        // Without the one of `self`.
        let uploads = Arc::strong_count(&upload) as u64 - 1;
        // For a moment, there is also the photo without the data of the camera.
        let needed = uploads * 2 * MAX_PHOTO_SIZE;
        self.check_space(self.min_free_space.saturating_add(needed), &texts::NO_ROOM)?;
        let object = Uuid::new_v4().to_string();
        let content = content.take(MAX_PHOTO_SIZE + 1);
        let stored = self
            .objects
            .put_object(&key(&object, CONTENT), content)
            .await;
        let size = match stored {
            Ok(stored) => stored.size,
            Err(error) => return Err(not_stored(error)),
        };
        let checked = if size > MAX_PHOTO_SIZE {
            Err(GroceryError::TooLarge)
        } else {
            self.check(&object).await
        };
        match checked {
            Ok((content_type, size)) => Ok(StoredPhoto {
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

    /// Fails with the text if less than this is free on the disk.
    pub(crate) fn check_space(&self, min: u64, text: &'static Text) -> Result<(), GroceryError> {
        let free = self.directory.free_space().map_err(GroceryError::Failed)?;
        if free < min {
            return Err(GroceryError::NoRoom(text));
        }
        Ok(())
    }

    /// Returns the type and the size of a photo, and removes what the camera added, e.g. where it was made.
    /// Others see the photo, and it can be sent to the AI.
    async fn check(&self, object: &str) -> Result<(&'static str, u64), GroceryError> {
        let reader = self.reader().await;
        let content = self.read(object).await?.ok_or(GroceryError::NotFound)?;
        let check = run_blocking(move || {
            let _reader = reader;
            let checked = images::check(&content);
            Ok(checked.map(|(content_type, kept)| {
                let is_same = kept == content;
                (content_type, kept, is_same)
            }))
        });
        let checked = check.await.map_err(GroceryError::Failed)?;
        let (content_type, kept, is_same) =
            checked.map_err(|error| match error == &texts::UNSUPPORTED_TYPE {
                true => GroceryError::UnsupportedType,
                false => GroceryError::Invalid(vec![error]),
            })?;
        if !is_same {
            let key = key(object, CONTENT);
            let replaced = self.objects.put_object(&key, kept.as_slice());
            replaced.await.map_err(not_stored)?;
        }
        Ok((content_type, kept.len() as u64))
    }

    #[cfg(test)]
    pub(crate) fn free_space(&self) -> u64 {
        self.directory.free_space().unwrap()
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
        stored.map_err(not_stored)?;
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
        const PAGE: usize = if cfg!(test) { 2 } else { 1000 };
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

/// Why a photo or a copy could not be stored.
fn not_stored(error: io::Error) -> GroceryError {
    match error.kind() {
        ErrorKind::StorageFull => GroceryError::NoRoom(&texts::NO_ROOM),
        _ => GroceryError::Failed(error),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_full_disk_is_not_an_unexpected_error() {
        let full = not_stored(ErrorKind::StorageFull.into());
        assert!(matches!(full, GroceryError::NoRoom(text) if text == &texts::NO_ROOM));
        let other = not_stored(ErrorKind::PermissionDenied.into());
        assert!(matches!(other, GroceryError::Failed(_)));
    }
}
