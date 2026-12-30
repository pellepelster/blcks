//! All constants of this crate (CODE-1).

// The file.

/// The size of the smallest database.
pub(crate) const PAGE: u64 = 4096;

// The key.

/// Prevents that the encrypted data key is used for something else.
pub(crate) const CONTEXT: &[u8] = b"blcks-database1";

// Migrations.

/// The table of refinery.
pub(crate) const HISTORY: &str = "refinery_schema_history";
