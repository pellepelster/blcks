//! All files of a directory.

use std::collections::HashSet;
use std::fs::{self, OpenOptions};
use std::io::{self, ErrorKind};
use std::os::unix::fs::OpenOptionsExt;
use std::path::{Path, PathBuf};
use std::sync::{PoisonError, RwLock};

use blcks_core::storage::private_files::{
    self, DeleteOnDrop, DirectoryLock, TEMPORARY, create_directory, remove_file, replace_file,
};
use blcks_core::storage::run_blocking;
use blcks_encryption::Key;
use blcks_encryption::envelope::StorageKey;
use tokio::fs::File;
use tokio::io::AsyncRead;
use uuid::Uuid;
use zeroize::Zeroizing;

use crate::content::{self, DecryptingReader};
use crate::metadata;

/// What a file consists of.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Part {
    Content,
    Metadata,
}

impl Part {
    fn extension(self) -> &'static str {
        match self {
            Self::Content => "data",
            Self::Metadata => "meta",
        }
    }
}

/// The key of a single file. Can only be used to read this file.
pub struct FileKey {
    id: Uuid,
    key: Key,
}

/// Content without metadata. It is deleted when this is dropped.
pub struct NewContent {
    id: Uuid,
    size: u64,
    key: Key,
    file: DeleteOnDrop,
}

impl NewContent {
    pub fn id(&self) -> Uuid {
        self.id
    }

    /// Without the overhead of the encryption.
    pub fn size(&self) -> u64 {
        self.size
    }
}

/// The IDs of all files. Files with other names were not created by this program.
#[derive(Default)]
pub struct FoundFiles {
    pub content: HashSet<Uuid>,
    pub metadata: HashSet<Uuid>,
}

impl FoundFiles {
    /// Whether there is neither content nor metadata.
    pub fn is_empty(&self) -> bool {
        self.content.is_empty() && self.metadata.is_empty()
    }
}

#[derive(Debug, PartialEq, Eq)]
pub enum KeyChange {
    Changed,
    Unchanged,
    /// Was deleted meanwhile.
    Gone,
    Damaged,
}

/// Uses only files in its directory.
pub struct EncryptedFiles {
    directory: PathBuf,
    /// New files use the first one. Never empty.
    keys: RwLock<Vec<StorageKey>>,
    /// So that no other process uses the same files.
    _lock: DirectoryLock,
}

impl EncryptedFiles {
    /// Creates the directory if it is missing. Fails if another process uses it, or without a key.
    /// Several keys are needed if a rotation was interrupted.
    pub fn open(directory: &Path, keys: &[StorageKey]) -> io::Result<Self> {
        if keys.is_empty() {
            return Err(io::Error::new(
                ErrorKind::InvalidInput,
                "at least one key is needed",
            ));
        }
        create_directory(directory)?;
        let files = Self {
            directory: directory.to_path_buf(),
            keys: RwLock::new(keys.to_vec()),
            _lock: DirectoryLock::new(directory)?,
        };
        if let Err(error) = files.remove_temporary() {
            eprintln!("could not delete temporary files: {error}");
        }
        Ok(files)
    }

    /// Deletes metadata that was not written completely, left over from a crash.
    fn remove_temporary(&self) -> io::Result<()> {
        for file in fs::read_dir(&self.directory)? {
            let name = file?.file_name();
            let Some((id, name)) = name.to_str().and_then(|name| Some((parse_id(name)?, name)))
            else {
                continue;
            };
            if name == format!("{id}.{TEMPORARY}") {
                remove_file(&self.directory.join(name))?;
            }
        }
        Ok(())
    }

    pub fn exists(directory: &Path) -> io::Result<bool> {
        directory.try_exists()
    }

    pub fn file_name(id: Uuid, part: Part) -> String {
        format!("{id}.{}", part.extension())
    }

    fn path(&self, id: Uuid, part: Part) -> PathBuf {
        self.directory.join(Self::file_name(id, part))
    }

    pub fn keys(&self) -> Vec<StorageKey> {
        let keys = self.keys.read().unwrap_or_else(PoisonError::into_inner);
        keys.clone()
    }

    pub fn use_key(&self, key: &StorageKey) {
        let mut keys = self.keys.write().unwrap_or_else(PoisonError::into_inner);
        keys.retain(|other| other != key);
        keys.insert(0, key.clone());
    }

    /// Once all files use the key. Waits until no file is read that could still need another one.
    pub fn use_only_key(&self, key: &StorageKey) {
        let mut keys = self.keys.write().unwrap_or_else(PoisonError::into_inner);
        // Otherwise another rotation was started since.
        if keys.first() == Some(key) {
            keys.truncate(1);
        }
    }

    /// Stores everything up to the end of the stream in a new file with a random ID. The content is
    /// on disk once this returns, but is only kept when its metadata is written.
    pub async fn write_content(&self, content: impl AsyncRead) -> io::Result<NewContent> {
        let id = Uuid::new_v4();
        let path = self.path(id, Part::Content);
        // Together, so that the file is also deleted if this is cancelled while it is created.
        let (file, guard) = run_blocking(move || {
            let file = OpenOptions::new()
                .write(true)
                .create_new(true)
                .mode(0o600)
                .open(&path)?;
            Ok((file, DeleteOnDrop::new(&path)))
        })
        .await?;
        let mut file = File::from_std(file);
        let key = Key::generate();
        let size = content::encrypt(content, &mut file, &key).await?;
        file.sync_all().await?;
        Ok(NewContent {
            id,
            size,
            key,
            file: guard,
        })
    }

    /// The file is complete and on disk once this returns. If it fails, the file has to be deleted.
    pub fn write_metadata(&self, metadata: &[u8], content: NewContent) -> io::Result<()> {
        let id = content.id;
        content.file.keep();
        // The metadata must not exist without the content.
        self.sync()?;
        let metadata = metadata::encrypt(id, metadata, &content.key, &self.keys()[0])?;
        replace_file(&self.path(id, Part::Metadata), &metadata)?;
        self.sync()
    }

    /// The metadata is erased from memory when it is dropped.
    pub fn read_metadata(&self, id: Uuid) -> io::Result<(Zeroizing<Vec<u8>>, FileKey)> {
        // Locked while the file is read, so that no key is removed that it needs.
        let keys = self.keys.read().unwrap_or_else(PoisonError::into_inner);
        let file = fs::read(self.path(id, Part::Metadata))?;
        let (metadata, key) = metadata::decrypt(id, file, &keys)?;
        Ok((metadata, FileKey { id, key }))
    }

    /// Can still be read if the file is deleted in the meantime.
    pub async fn read_content(&self, key: FileKey, size: u64) -> io::Result<DecryptingReader> {
        let file = File::open(self.path(key.id, Part::Content)).await?;
        DecryptingReader::new(file, key.key, size).await
    }

    /// Encrypts the data key with the first key. Is only on disk after `sync`. Must not be called while
    /// the same file is written or deleted.
    pub fn change_key(&self, id: Uuid) -> io::Result<KeyChange> {
        let path = self.path(id, Part::Metadata);
        let file = match fs::read(&path) {
            Ok(file) => file,
            Err(error) if error.kind() == ErrorKind::NotFound => return Ok(KeyChange::Gone),
            Err(error) => return Err(error),
        };
        match metadata::change_key(id, file, &self.keys()) {
            Ok(Some(file)) => {
                replace_file(&path, &file)?;
                Ok(KeyChange::Changed)
            }
            Ok(None) => Ok(KeyChange::Unchanged),
            Err(error) if error.kind() == ErrorKind::InvalidData => Ok(KeyChange::Damaged),
            Err(error) => Err(error),
        }
    }

    /// Files that were created, changed or deleted stay so after a power loss.
    pub fn sync(&self) -> io::Result<()> {
        private_files::sync_directory(&self.directory)
    }

    /// The metadata is deleted first, because content without it is not used.
    pub fn delete(&self, id: Uuid) -> io::Result<()> {
        self.delete_part(id, Part::Metadata)?;
        self.sync()?;
        self.delete_part(id, Part::Content)
    }

    /// Also succeeds if there is no such file.
    pub fn delete_part(&self, id: Uuid, part: Part) -> io::Result<()> {
        remove_file(&self.path(id, part))
    }

    pub fn list(&self) -> io::Result<FoundFiles> {
        let mut found = FoundFiles::default();
        for file in fs::read_dir(&self.directory)? {
            let name = file?.file_name();
            let Some(name) = name.to_str() else { continue };
            let Some(id) = parse_id(name) else { continue };
            for (part, ids) in [
                (Part::Content, &mut found.content),
                (Part::Metadata, &mut found.metadata),
            ] {
                if name == Self::file_name(id, part) {
                    ids.insert(id);
                }
            }
        }
        Ok(found)
    }
}

/// An ID can be written in several ways, so the whole name has to be compared too.
fn parse_id(name: &str) -> Option<Uuid> {
    name.split('.').next()?.parse().ok()
}

#[cfg(test)]
mod tests {
    use std::future::poll_fn;
    use std::os::unix::fs::PermissionsExt;
    use std::task::Poll;
    use std::time::Duration;

    use blcks_encryption::Secret;
    use tempfile::TempDir;
    use tokio::io::AsyncReadExt;

    use super::*;
    use crate::constants::{CHUNK, SEALED_CHUNK};

    const CONTENT: &[u8] = b"content-that-must-not-be-readable";
    const METADATA: &[u8] = b"metadata-that-must-not-be-readable";

    fn key(secret: &str) -> StorageKey {
        StorageKey::derive(&Secret::new(secret.repeat(2)).unwrap())
    }

    fn old() -> StorageKey {
        key("0123456789abcdef")
    }

    fn new() -> StorageKey {
        key("fedcba9876543210")
    }

    fn open(directory: &TempDir) -> EncryptedFiles {
        EncryptedFiles::open(directory.path(), &[old()]).unwrap()
    }

    async fn write(files: &EncryptedFiles, content: &[u8]) -> Uuid {
        let written = files.write_content(content).await.unwrap();
        assert_eq!(written.size(), content.len() as u64);
        let id = written.id();
        files.write_metadata(METADATA, written).unwrap();
        id
    }

    async fn read(files: &EncryptedFiles, id: Uuid, size: usize) -> io::Result<Vec<u8>> {
        let (metadata, key) = files.read_metadata(id)?;
        assert_eq!(*metadata, METADATA);
        let mut content = Vec::new();
        let mut reader = files.read_content(key, size as u64).await?;
        reader.read_to_end(&mut content).await?;
        Ok(content)
    }

    fn count(directory: &TempDir) -> usize {
        fs::read_dir(directory.path()).unwrap().count()
    }

    #[tokio::test]
    async fn returns_what_was_written() {
        let directory = TempDir::new().unwrap();
        let files = open(&directory);
        for length in [0, 1, CHUNK - 1, CHUNK, CHUNK + 1, 3 * CHUNK + 5] {
            let content: Vec<u8> = (0..length).map(|_| fastrand::u8(..)).collect();
            let id = write(&files, &content).await;
            assert!(read(&files, id, length).await.unwrap() == content);
            files.delete(id).unwrap();
            assert_eq!(count(&directory), 0);
        }
    }

    #[tokio::test]
    async fn data_2_stores_only_encrypted_files() {
        let directory = TempDir::new().unwrap();
        write(&open(&directory), CONTENT).await;
        assert_eq!(count(&directory), 2);
        for file in fs::read_dir(directory.path()).unwrap() {
            let path = file.unwrap().path();
            let content = fs::read(&path).unwrap();
            for text in [CONTENT, METADATA] {
                assert!(!content.windows(text.len()).any(|w| w == text));
            }
            let mode = fs::metadata(path).unwrap().permissions().mode();
            assert_eq!(mode & 0o777, 0o600);
        }
    }

    #[tokio::test]
    async fn keeps_content_only_with_metadata() {
        let directory = TempDir::new().unwrap();
        let files = open(&directory);
        drop(files.write_content(CONTENT).await.unwrap());
        assert_eq!(count(&directory), 0);

        let (_writer, endless) = tokio::io::duplex(1);
        let endless = files.write_content(endless);
        tokio::time::timeout(Duration::from_millis(50), endless)
            .await
            .err()
            .unwrap();
        assert_eq!(count(&directory), 0);
    }

    #[test]
    fn leaves_nothing_if_it_is_cancelled_while_the_file_is_created() {
        let directory = TempDir::new().unwrap();
        let files = open(&directory);
        let runtime = tokio::runtime::Runtime::new().unwrap();
        for _ in 0..50 {
            let mut write = Box::pin(files.write_content(CONTENT));
            // Starts to create the file, and is dropped without waiting for it.
            runtime.block_on(poll_fn(|context| {
                let _ = write.as_mut().poll(context);
                Poll::Ready(())
            }));
        }
        // Waits for the threads that still create files.
        drop(runtime);
        assert_eq!(count(&directory), 0);
    }

    #[tokio::test]
    async fn detects_modified_files() {
        let directory = TempDir::new().unwrap();
        let files = open(&directory);
        let content = vec![1; 2 * CHUNK + 10];
        let id = write(&files, &content).await;
        let other_id = write(&files, &content).await;
        for part in [Part::Content, Part::Metadata] {
            let path = files.path(id, part);
            let original = fs::read(&path).unwrap();
            let other = fs::read(files.path(other_id, part)).unwrap();
            let extended = [&original[..], &[0]].concat();
            let mut modified = vec![vec![], original[..50].to_vec(), other, extended];
            for index in [0, 40, 80, original.len() - 1] {
                let mut changed = original.clone();
                changed[index] ^= 1;
                modified.push(changed);
            }
            if part == Part::Content {
                modified.push(original[..2 * SEALED_CHUNK].to_vec());
                let mut swapped = original.clone();
                let (first, second) = swapped.split_at_mut(SEALED_CHUNK);
                first.swap_with_slice(&mut second[..SEALED_CHUNK]);
                modified.push(swapped);
            }
            for (index, file) in modified.into_iter().enumerate() {
                fs::write(&path, file).unwrap();
                let error = read(&files, id, content.len()).await.unwrap_err();
                assert_eq!(error.kind(), ErrorKind::InvalidData, "{part:?} {index}");
            }
            fs::write(&path, original).unwrap();
            assert!(read(&files, id, content.len()).await.unwrap() == content);
        }
    }

    #[tokio::test]
    async fn changes_the_key_of_a_file() {
        let directory = TempDir::new().unwrap();
        let files = open(&directory);
        let first = write(&files, CONTENT).await;
        let content = fs::read(files.path(first, Part::Content)).unwrap();
        files.use_key(&new());
        // Files with both keys can be read until all are changed.
        let second = write(&files, CONTENT).await;
        for id in [first, second] {
            assert_eq!(read(&files, id, CONTENT.len()).await.unwrap(), CONTENT);
        }
        assert_eq!(files.change_key(first).unwrap(), KeyChange::Changed);
        assert_eq!(files.change_key(first).unwrap(), KeyChange::Unchanged);
        assert_eq!(files.change_key(second).unwrap(), KeyChange::Unchanged);
        let missing = Uuid::new_v4();
        assert_eq!(files.change_key(missing).unwrap(), KeyChange::Gone);
        // Another rotation was started before the first one has ended, so its key is still needed.
        files.use_only_key(&old());
        assert!(files.keys() == [new(), old()]);
        files.use_only_key(&new());
        assert!(files.keys() == [new()]);
        assert_eq!(read(&files, first, CONTENT.len()).await.unwrap(), CONTENT);
        assert!(fs::read(files.path(first, Part::Content)).unwrap() == content);
        fs::write(files.path(first, Part::Metadata), "damaged").unwrap();
        assert_eq!(files.change_key(first).unwrap(), KeyChange::Damaged);
        drop(files);

        let files = open(&directory);
        let error = read(&files, second, CONTENT.len()).await.unwrap_err();
        assert!(error.to_string().contains("different secret"), "{error}");
    }

    #[tokio::test]
    async fn lists_only_its_own_files() {
        let directory = TempDir::new().unwrap();
        let files = open(&directory);
        assert!(files.list().unwrap().is_empty());
        let id = write(&files, CONTENT).await;
        let other = Uuid::new_v4();
        for name in [
            "unknown.data".to_string(),
            "unknown".to_string(),
            format!("{other}.other"),
            format!("{other}.data.meta"),
            // The same ID, but no other function would find the file.
            format!("{}.meta", other.simple()),
            format!("{}.meta", other.braced()),
            format!("{}.data", other.urn()),
        ] {
            fs::write(directory.path().join(name), "").unwrap();
        }
        let found = files.list().unwrap();
        assert_eq!(found.content, HashSet::from([id]));
        assert_eq!(found.metadata, HashSet::from([id]));
    }

    #[tokio::test]
    async fn removes_temporary_files_of_a_crash() {
        let directory = TempDir::new().unwrap();
        let id = write(&open(&directory), CONTENT).await;
        let temporary = directory.path().join(format!("{id}.tmp"));
        fs::write(&temporary, "incomplete").unwrap();
        let unknown = directory.path().join("unknown.tmp");
        fs::write(&unknown, "").unwrap();
        let files = open(&directory);
        assert!(!temporary.exists() && unknown.exists());
        assert_eq!(read(&files, id, CONTENT.len()).await.unwrap(), CONTENT);

        // It can still be used if this fails.
        drop(files);
        fs::create_dir(&temporary).unwrap();
        let files = open(&directory);
        assert_eq!(read(&files, id, CONTENT.len()).await.unwrap(), CONTENT);
    }

    #[test]
    fn can_not_be_opened_without_a_key() {
        let root = TempDir::new().unwrap();
        let directory = root.path().join("a");
        let error = EncryptedFiles::open(&directory, &[]).err().unwrap();
        assert_eq!(error.kind(), ErrorKind::InvalidInput);
        assert!(!directory.exists());
    }

    #[test]
    fn can_only_be_opened_once() {
        let root = TempDir::new().unwrap();
        let directory = root.path().join("a/b");
        let open = || EncryptedFiles::open(&directory, &[old()]);
        assert!(!EncryptedFiles::exists(&directory).unwrap());
        let files = open().unwrap();
        assert!(EncryptedFiles::exists(&directory).unwrap());
        let error = open().err().unwrap();
        assert!(error.to_string().contains("another process"), "{error}");
        drop(files);
        open().unwrap();
    }
}
