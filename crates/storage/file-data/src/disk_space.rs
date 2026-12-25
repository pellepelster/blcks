//! How much space is left for files.

use std::io;
use std::path::Path;

#[derive(Clone, Copy, Debug)]
pub struct DiskSpace {
    /// In bytes, without the space that is reserved for the system.
    pub free: u64,
    pub total: u64,
}

/// Of the file system that contains this directory.
pub fn disk_space(directory: &Path) -> io::Result<DiskSpace> {
    let stat = rustix::fs::statvfs(directory)?;
    Ok(DiskSpace {
        free: stat.f_bavail.saturating_mul(stat.f_frsize),
        total: stat.f_blocks.saturating_mul(stat.f_frsize),
    })
}
