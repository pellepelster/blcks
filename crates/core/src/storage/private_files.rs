//! Files and directories that only the current user can access, and that survive a crash.

// Only used by the parts that can use the disk (DATA-3).
#![allow(clippy::disallowed_methods, clippy::disallowed_types)]

use std::fs::{self, DirBuilder, File, OpenOptions, Permissions, TryLockError};
use std::io::{self, ErrorKind, Write};
use std::os::unix::fs::{DirBuilderExt, OpenOptionsExt, PermissionsExt};
use std::path::{Path, PathBuf};

use blcks_module_api::BoxError;
use uuid::Uuid;

/// Extension of files that are not complete yet.
pub const TEMPORARY: &str = "tmp";

/// Creates a directory, and all missing parents.
pub fn create_directory(path: &Path) -> io::Result<()> {
    let create = || DirBuilder::new().mode(0o700).create(path);
    let mut created = create();
    if let (Err(error), Some(parent)) = (&created, parent(path))
        && error.kind() == ErrorKind::NotFound
    {
        create_directory(parent)?;
        created = create();
    }
    match created {
        // Otherwise it could be missing after a power loss, with everything in it.
        Ok(()) => sync_parent(path),
        Err(error) if error.kind() == ErrorKind::AlreadyExists && path.is_dir() => {
            fs::set_permissions(path, Permissions::from_mode(0o700))
        }
        Err(error) => Err(error),
    }
}

/// Creates a file, and fails if it exists. It only appears at the path once it is complete, and is on
/// disk once this returns. Gets the empty file and its temporary path, to fill it.
pub fn create_file(
    path: &Path,
    fill: impl FnOnce(&File, &Path) -> Result<(), BoxError>,
) -> Result<(), BoxError> {
    // Another process could create the same file, so they must not use the same temporary one.
    let temporary = path.with_extension(format!("{}.{TEMPORARY}", Uuid::new_v4()));
    let _temporary = write_temporary(&temporary, |file| fill(file, &temporary))?;
    // Unlike renaming, this does not replace an existing file.
    fs::hard_link(&temporary, path)?;
    Ok(sync_parent(path)?)
}

/// Creates or replaces a file. There is always a complete one at the path, but after a power loss it
/// can be the old one, until the directory was synced. So this only has to be done once for many
/// files. Must not be called for the same file at the same time.
pub fn replace_file(path: &Path, content: &[u8]) -> io::Result<()> {
    let temporary = path.with_extension(TEMPORARY);
    // Left over from a crash
    remove_file(&temporary)?;
    let guard = write_temporary(&temporary, |mut file| file.write_all(content))?;
    fs::rename(&temporary, path)?;
    guard.keep();
    Ok(())
}

/// Deletes what `create_file` and `replace_file` left over for this path after a crash. Files that
/// only differ in their extension share it.
pub fn remove_temporary(path: &Path) -> io::Result<()> {
    remove_file(&path.with_extension(TEMPORARY))?;
    let (Some(directory), Some(name)) = (parent(path), path.file_stem()) else {
        return Ok(());
    };
    for file in fs::read_dir(directory)? {
        let file = file?.path();
        let id = file.file_stem().map(Path::new).and_then(Path::extension);
        let id = id.and_then(|id| id.to_str()?.parse::<Uuid>().ok());
        let is_temporary = id.is_some_and(|id| {
            let temporary = Path::new(name).with_added_extension(format!("{id}.{TEMPORARY}"));
            file.file_name() == Some(temporary.as_os_str())
        });
        if is_temporary {
            remove_file(&file)?;
        }
    }
    Ok(())
}

/// Next to the actual file, so that nothing is stored outside of the data directory (DATA-1).
fn write_temporary<E: From<io::Error>>(
    path: &Path,
    fill: impl FnOnce(&File) -> Result<(), E>,
) -> Result<DeleteOnDrop, E> {
    let file = OpenOptions::new()
        .read(true)
        .write(true)
        .create_new(true)
        .mode(0o600)
        .open(path)?;
    let guard = DeleteOnDrop::new(path);
    fill(&file)?;
    file.sync_all()?;
    Ok(guard)
}

/// Deletes a file when it is dropped, unless it is kept.
pub struct DeleteOnDrop(Option<PathBuf>);

impl DeleteOnDrop {
    pub fn new(path: &Path) -> Self {
        Self(Some(path.to_path_buf()))
    }

    pub fn keep(mut self) {
        self.0 = None;
    }
}

impl Drop for DeleteOnDrop {
    fn drop(&mut self) {
        if let Some(path) = &self.0 {
            let _ = fs::remove_file(path);
        }
    }
}

/// Also succeeds if there is no such file.
pub fn remove_file(path: &Path) -> io::Result<()> {
    match fs::remove_file(path) {
        Err(error) if error.kind() != ErrorKind::NotFound => Err(error),
        _ => Ok(()),
    }
}

/// Files that were created, renamed or deleted stay so after a power loss.
pub fn sync_directory(path: &Path) -> io::Result<()> {
    File::open(path)?.sync_all()
}

/// Creates the directory of a file, and all missing parents.
pub fn create_parent(path: &Path) -> io::Result<()> {
    parent(path).map_or(Ok(()), create_directory)
}

/// Like `sync_directory`, for the directory of a file.
pub fn sync_parent(path: &Path) -> io::Result<()> {
    parent(path).map_or(Ok(()), sync_directory)
}

fn parent(path: &Path) -> Option<&Path> {
    path.parent().map(|parent| match parent.as_os_str().len() {
        0 => Path::new("."),
        _ => parent,
    })
}

/// Prevents that another process locks the same directory, until this is dropped.
pub struct DirectoryLock(File);

impl DirectoryLock {
    pub fn new(path: &Path) -> io::Result<Self> {
        let directory = File::open(path)?;
        match directory.try_lock() {
            Ok(()) => Ok(Self(directory)),
            Err(TryLockError::WouldBlock) => Err(io::Error::new(
                ErrorKind::WouldBlock,
                "it is used by another process",
            )),
            Err(TryLockError::Error(error)) => Err(error),
        }
    }
}

impl Drop for DirectoryLock {
    fn drop(&mut self) {
        // Closing it is not enough if a process that is just being started has inherited the file.
        let _ = self.0.unlock();
    }
}

#[cfg(test)]
mod tests {
    use tempfile::TempDir;

    use super::*;

    fn mode(path: &Path) -> u32 {
        fs::metadata(path).unwrap().permissions().mode() & 0o777
    }

    fn count(directory: &TempDir) -> usize {
        fs::read_dir(directory.path()).unwrap().count()
    }

    #[test]
    fn creates_missing_directories() {
        let directory = TempDir::new().unwrap();
        let path = directory.path().join("a/b/c");
        create_directory(&path).unwrap();
        create_directory(&path).unwrap();
        assert_eq!(mode(&path), 0o700);
        assert_eq!(mode(&directory.path().join("a")), 0o700);
        let file = directory.path().join("file");
        fs::write(&file, "").unwrap();
        create_directory(&file).unwrap_err();
    }

    #[test]
    fn restricts_existing_directories() {
        let directory = TempDir::new().unwrap();
        let path = directory.path().join("private");
        fs::create_dir(&path).unwrap();
        fs::set_permissions(&path, Permissions::from_mode(0o775)).unwrap();
        create_directory(&path).unwrap();
        assert_eq!(mode(&path), 0o700);
    }

    #[test]
    fn creates_only_complete_files() {
        let directory = TempDir::new().unwrap();
        let path = directory.path().join("file.x");
        let result = create_file(&path, |mut file, _| {
            file.write_all(b"incomplete")?;
            assert!(!path.exists());
            Err("failed".into())
        });
        assert_eq!(result.unwrap_err().to_string(), "failed");
        assert_eq!(count(&directory), 0);

        create_file(&path, |mut file, _| Ok(file.write_all(b"first")?)).unwrap();
        assert_eq!(mode(&path), 0o600);
        // Never replaced, also not if it was created in the meantime.
        create_file(&path, |mut file, _| Ok(file.write_all(b"second")?)).unwrap_err();
        assert_eq!(fs::read(&path).unwrap(), b"first");
        assert_eq!(count(&directory), 1);
    }

    #[test]
    fn replaces_files() {
        let directory = TempDir::new().unwrap();
        let path = directory.path().join("file.x");
        for content in [&b"first"[..], b"second"] {
            fs::write(directory.path().join("file.tmp"), "incomplete").unwrap();
            replace_file(&path, content).unwrap();
            assert_eq!(fs::read(&path).unwrap(), content);
            assert_eq!(mode(&path), 0o600);
            assert_eq!(count(&directory), 1);
        }
        // A directory can not be replaced, and nothing is left over.
        let path = directory.path().join("directory");
        fs::create_dir(&path).unwrap();
        replace_file(&path, b"x").unwrap_err();
        assert_eq!(count(&directory), 2);
    }

    #[test]
    fn removes_only_temporary_files_of_the_same_path() {
        let directory = TempDir::new().unwrap();
        let id = Uuid::new_v4();
        let kept = [
            "a.db".to_string(),
            "b.tmp".to_string(),
            format!("b.{id}.tmp"),
            format!("a.{id}.other"),
            format!("a.{}.tmp", id.simple()),
            "a.x.tmp".to_string(),
        ];
        let removed = ["a.tmp".to_string(), format!("a.{id}.tmp")];
        for name in kept.iter().chain(&removed) {
            fs::write(directory.path().join(name), "").unwrap();
        }
        for _ in 0..2 {
            remove_temporary(&directory.path().join("a.db")).unwrap();
            assert_eq!(count(&directory), kept.len());
        }
        assert!(kept.iter().all(|name| directory.path().join(name).exists()));
    }

    #[test]
    fn can_only_be_locked_once() {
        let directory = TempDir::new().unwrap();
        let lock = || DirectoryLock::new(directory.path());
        let first = lock().unwrap();
        let error = lock().err().unwrap();
        assert!(error.to_string().contains("another process"), "{error}");
        let _inherited = first.0.try_clone().unwrap();
        drop(first);
        lock().unwrap();
    }
}
