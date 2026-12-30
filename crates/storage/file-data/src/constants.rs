//! All constants of this crate (CODE-1).

use blcks_encryption::envelope::TAG;

// The content.

pub(crate) const CHUNK: usize = 64 * 1024;
pub(crate) const SEALED_CHUNK: usize = CHUNK + TAG;

// The size.

/// The unit of `MetadataExt::blocks`, independent of the file system.
pub(crate) const BLOCK: u64 = 512;
