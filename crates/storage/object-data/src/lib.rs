//! Objects with a key, metadata, and content of any size. They are only stored on this node, not
//! replicated.

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

mod constants;
mod index;
mod metadata;
mod object;
mod repair;
mod storage;
mod storage_key_rotation;

use std::io;

use blcks_encryption::envelope::StorageKey;
use blcks_module::Progress;
use tokio::io::AsyncRead;

pub use self::object::{Object, ObjectKey, ObjectList, ObjectMetadata};
pub use self::storage::FilesystemObjectStorage;
pub use self::storage_key_rotation::{RotationError, RotationReport};

/// Stores objects by key, similar to S3. Content is streamed, so it does not need to fit into
/// memory.
pub trait ObjectStorage: Send + Sync + 'static {
    /// The content is only complete if its end is reached without an error.
    type Content: AsyncRead + Send + Unpin + 'static;

    /// Stores everything up to the end of the stream, and replaces an existing object. The new
    /// object is available once it is stored completely. If this fails or is cancelled before, the
    /// existing one is kept.
    fn put_object(
        &self,
        key: &ObjectKey,
        content: impl AsyncRead + Send,
    ) -> impl Future<Output = io::Result<ObjectMetadata>> + Send;

    /// The content can still be read if the object is replaced or deleted in the meantime.
    fn get_object(
        &self,
        key: &ObjectKey,
    ) -> impl Future<Output = io::Result<Option<Object<Self::Content>>>> + Send;

    fn head_object(
        &self,
        key: &ObjectKey,
    ) -> impl Future<Output = io::Result<Option<ObjectMetadata>>> + Send;

    /// Also succeeds if there is no such object.
    fn delete_object(&self, key: &ObjectKey) -> impl Future<Output = io::Result<()>> + Send;

    /// Lists objects whose key starts with the prefix, sorted by key. The next page starts after the
    /// last key of the previous one. A list with a limit of 0 is empty, and never truncated.
    fn list_objects(
        &self,
        prefix: &str,
        start_after: Option<&ObjectKey>,
        limit: usize,
    ) -> impl Future<Output = io::Result<ObjectList>> + Send;

    /// Encrypts the data keys of all objects with a new storage key, the content does not change. If it
    /// is stopped or fails, it can be continued by calling this again with the same one. Objects can
    /// be used meanwhile, and new ones use the new storage key.
    fn rotate_storage_key(
        &self,
        new_storage_key: &StorageKey,
        progress: Progress,
    ) -> impl Future<Output = Result<RotationReport, RotationError>> + Send;
}
