//! Remembers that the secret of a node is being changed, also after a crash.
//!
//! The marker is an empty file outside of the encrypted files. It exists while some data keys could
//! still be encrypted with the old secret.

use std::io;
use std::path::Path;

use blcks_core::storage::private_files::{remove_file, replace_file, sync_directory};

pub fn exists(marker: &Path) -> io::Result<bool> {
    marker.try_exists()
}

/// Is on disk once this returns.
pub fn create(marker: &Path) -> io::Result<()> {
    replace_file(marker, &[])?;
    marker.parent().map_or(Ok(()), sync_directory)
}

/// Also succeeds if there is no marker.
pub fn remove(marker: &Path) -> io::Result<()> {
    remove_file(marker)?;
    marker.parent().map_or(Ok(()), sync_directory)
}

#[cfg(test)]
mod tests {
    use std::fs;
    use std::os::unix::fs::PermissionsExt;

    use tempfile::TempDir;

    use super::*;

    #[test]
    fn can_be_created_and_removed_repeatedly() {
        let directory = TempDir::new().unwrap();
        let marker = directory.path().join("marker");
        for _ in 0..2 {
            create(&marker).unwrap();
            assert!(exists(&marker).unwrap());
        }
        let mode = fs::metadata(&marker).unwrap().permissions().mode();
        assert_eq!(mode & 0o777, 0o600);
        for _ in 0..2 {
            remove(&marker).unwrap();
            assert!(!exists(&marker).unwrap());
        }
        assert_eq!(fs::read_dir(directory.path()).unwrap().count(), 0);
    }
}
