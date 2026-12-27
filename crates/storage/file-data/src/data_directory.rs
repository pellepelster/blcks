//! The directory that contains everything a node stores (DATA-1).

use std::fs::{self, Metadata};
use std::io::{self, ErrorKind};
use std::os::unix::fs::MetadataExt;
use std::path::{Path, PathBuf};

use blcks_core::storage::private_files::create_directory;

/// The unit of `MetadataExt::blocks`, independent of the file system.
const BLOCK: u64 = 512;

pub struct DataDirectory(PathBuf);

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct Usage {
    pub files: u64,
    /// On the disk, which can be more or less than the length of the files.
    pub bytes: u64,
}

impl DataDirectory {
    /// If it is missing, it is created so that only the current user can access it. An existing one is
    /// not changed, because it can belong to somebody else, e.g. if it is a volume.
    pub fn open(path: &Path) -> io::Result<Self> {
        if !path.is_dir() {
            create_directory(path)?;
        }
        Ok(Self(path.to_path_buf()))
    }

    /// Of all files in the directory, and in all directories below it. Never opens a file, and does not
    /// follow links. Files that are deleted in the meantime are ignored, and also directories that can
    /// not be read, e.g. `lost+found` of a volume. They can not contain files of this node.
    pub fn usage(&self) -> io::Result<Usage> {
        let mut usage = Usage::default();
        let mut directories = Vec::new();
        let mut entries = fs::read_dir(&self.0)?;
        loop {
            for entry in entries {
                let entry = entry?;
                let Some(metadata) = existing(entry.metadata())? else {
                    continue;
                };
                if metadata.is_dir() {
                    directories.push(entry.path());
                } else if metadata.is_file() {
                    usage.files += 1;
                    usage.bytes = usage.bytes.saturating_add(size_on_disk(&metadata));
                }
            }
            entries = loop {
                let Some(directory) = directories.pop() else {
                    return Ok(usage);
                };
                match existing(fs::read_dir(directory)) {
                    Ok(Some(entries)) => break entries,
                    Ok(None) => {}
                    Err(error) if error.kind() == ErrorKind::PermissionDenied => {}
                    Err(error) => return Err(error),
                }
            };
        }
    }

    /// In bytes, without the space that is reserved for the system.
    pub fn free_space(&self) -> io::Result<u64> {
        let stat = rustix::fs::statvfs(&self.0)?;
        Ok(stat.f_bavail.saturating_mul(stat.f_frsize))
    }
}

fn size_on_disk(metadata: &Metadata) -> u64 {
    metadata.blocks().saturating_mul(BLOCK)
}

fn existing<T>(result: io::Result<T>) -> io::Result<Option<T>> {
    match result {
        Ok(value) => Ok(Some(value)),
        Err(error) if error.kind() == ErrorKind::NotFound => Ok(None),
        Err(error) => Err(error),
    }
}

#[cfg(test)]
mod tests {
    use std::fs::Permissions;
    use std::os::unix::fs::{PermissionsExt, symlink};

    use tempfile::TempDir;

    use super::*;

    fn mode(path: &Path) -> u32 {
        fs::metadata(path).unwrap().permissions().mode() & 0o777
    }

    #[test]
    fn creates_only_a_missing_directory() {
        let root = TempDir::new().unwrap();
        let path = root.path().join("a/b");
        DataDirectory::open(&path).unwrap();
        assert_eq!(mode(&path), 0o700);
        fs::set_permissions(&path, Permissions::from_mode(0o750)).unwrap();
        DataDirectory::open(&path).unwrap();
        assert_eq!(mode(&path), 0o750);

        let file = root.path().join("file");
        fs::write(&file, "").unwrap();
        assert!(DataDirectory::open(&file).is_err());
    }

    #[test]
    fn module_5_counts_files_without_opening_them() {
        let root = TempDir::new().unwrap();
        let outside = root.path().join("outside");
        fs::write(&outside, "x").unwrap();
        let path = root.path().join("data");
        let directory = DataDirectory::open(&path).unwrap();
        assert_eq!(directory.usage().unwrap(), Usage::default());

        fs::create_dir_all(path.join("modules/a")).unwrap();
        let content = vec![1; 100_000];
        let mut expected = 0;
        for name in ["first", "modules/second", "modules/a/third"] {
            let file = path.join(name);
            fs::write(&file, &content).unwrap();
            // Can not be opened, at least not by a normal user.
            fs::set_permissions(&file, Permissions::from_mode(0o000)).unwrap();
            expected += fs::metadata(&file).unwrap().blocks() * BLOCK;
        }
        symlink(&outside, path.join("link")).unwrap();
        symlink(root.path(), path.join("modules/loop")).unwrap();
        let usage = directory.usage().unwrap();
        assert_eq!(usage.files, 3);
        assert_eq!(usage.bytes, expected);
        assert!(directory.free_space().unwrap() > 0);

        let unreadable = path.join("lost+found");
        fs::create_dir(&unreadable).unwrap();
        fs::set_permissions(&unreadable, Permissions::from_mode(0o000)).unwrap();
        assert_eq!(directory.usage().unwrap(), usage);
    }
}
