//! All constants of this crate (CODE-1).

use blcks_database_sqlite::{Migration, migration};

// The index.

/// A new one is also needed if the format of an entry changes. It can just delete all entries, because
/// missing ones are added again. An index that can not be migrated is generated again too.
pub(crate) const MIGRATIONS: &[Migration] = &[migration!("V1__create_objects")];

// The metadata.

pub(crate) const FORMAT: u32 = 1;

// The repair.

pub(crate) const DELETING: &str = "deleting unused files";

// The rotation of the keys.

pub(crate) const STEP: &str = "changing the keys of objects";
