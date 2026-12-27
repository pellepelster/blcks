//! Finds and lists objects by key, without reading their metadata files.
//!
//! It contains nothing that is not in the metadata files too, so it can be generated from them.

use std::collections::BTreeMap;
use std::path::Path;
use std::time::SystemTime;

use blcks_database_sqlite::{EncryptedDatabase, Migration, migration};
use blcks_encryption::envelope::StorageKey;
use blcks_module::BoxError;
use serde::{Deserialize, Serialize};
use uuid::Uuid;

use super::metadata::StoredMetadata;
use super::{ObjectKey, ObjectList, ObjectMetadata};

/// A new one is also needed if the format of an entry changes. It can just delete all entries, because
/// missing ones are added again. An index that can not be migrated is generated again too.
const MIGRATIONS: &[Migration] = &[migration!("V1__create_objects")];

#[derive(Clone, PartialEq, Serialize, Deserialize)]
pub(crate) struct IndexEntry {
    /// The name of the files.
    pub(crate) id: Uuid,
    pub(crate) size: u64,
    pub(crate) last_modified: SystemTime,
    pub(crate) version: u64,
}

impl IndexEntry {
    pub(crate) fn new(id: Uuid, metadata: &StoredMetadata) -> Self {
        Self {
            id,
            size: metadata.size,
            last_modified: metadata.last_modified,
            version: metadata.version,
        }
    }

    pub(crate) fn metadata(&self, key: ObjectKey) -> ObjectMetadata {
        ObjectMetadata {
            key,
            size: self.size,
            last_modified: self.last_modified,
        }
    }
}

pub(crate) struct ObjectIndex(EncryptedDatabase);

impl ObjectIndex {
    /// Opens the index, or creates an empty one.
    pub(crate) fn open(path: &Path, storage_keys: &[StorageKey]) -> Result<Self, BoxError> {
        let database = EncryptedDatabase::open(path, storage_keys, MIGRATIONS)?;
        Ok(Self(database))
    }

    /// Uses the first storage key from now on, the others are only used to decrypt the data key.
    pub(crate) fn change_storage_key(&self, storage_keys: &[StorageKey]) -> Result<(), BoxError> {
        Ok(self.0.change_key(storage_keys)?)
    }

    pub(crate) fn all(&self) -> Result<BTreeMap<String, IndexEntry>, BoxError> {
        self.0.read(|connection| {
            let mut select = connection.prepare_cached("SELECT key, entry FROM objects")?;
            let mut rows = select.query([])?;
            let mut entries = BTreeMap::new();
            while let Some(row) = rows.next()? {
                entries.insert(row.get(0)?, decode(row.get_ref(1)?.as_blob()?)?);
            }
            Ok(entries)
        })
    }

    pub(crate) fn get(&self, key: &ObjectKey) -> Result<Option<IndexEntry>, BoxError> {
        self.0.read(|connection| {
            let mut select =
                connection.prepare_cached("SELECT entry FROM objects WHERE key = ?1")?;
            let mut rows = select.query([key.as_str()])?;
            match rows.next()? {
                Some(row) => Ok(Some(decode(row.get_ref(0)?.as_blob()?)?)),
                None => Ok(None),
            }
        })
    }

    /// Applies all changes at once, `None` removes an entry.
    pub(crate) fn change<'a>(
        &self,
        changes: impl IntoIterator<Item = (&'a str, Option<IndexEntry>)>,
    ) -> Result<(), BoxError> {
        self.0.write(|transaction| {
            let mut set = transaction
                .prepare_cached("INSERT OR REPLACE INTO objects (key, entry) VALUES (?1, ?2)")?;
            let mut delete = transaction.prepare_cached("DELETE FROM objects WHERE key = ?1")?;
            for (key, entry) in changes {
                match entry {
                    Some(entry) => set.execute((key, serde_json::to_vec(&entry)?))?,
                    None => delete.execute([key])?,
                };
            }
            Ok(())
        })
    }

    pub(crate) fn list(
        &self,
        prefix: &str,
        start_after: Option<&ObjectKey>,
        limit: usize,
    ) -> Result<ObjectList, BoxError> {
        let mut list = ObjectList {
            objects: Vec::new(),
            is_truncated: false,
        };
        // It could never be continued, because there is no last key.
        if limit == 0 {
            return Ok(list);
        }
        // Keys are compared by their bytes, so all with the same prefix are next to each other.
        let (start, select) = match start_after {
            Some(key) if key.as_str() >= prefix => (
                key.as_str(),
                "SELECT key, entry FROM objects WHERE key > ?1 ORDER BY key",
            ),
            _ => (
                prefix,
                "SELECT key, entry FROM objects WHERE key >= ?1 ORDER BY key",
            ),
        };
        self.0.read(|connection| {
            let mut select = connection.prepare_cached(select)?;
            let mut rows = select.query([start])?;
            while let Some(row) = rows.next()? {
                let key = row.get_ref(0)?.as_str()?;
                if !key.starts_with(prefix) {
                    break;
                }
                if list.objects.len() == limit {
                    list.is_truncated = true;
                    break;
                }
                let entry = decode(row.get_ref(1)?.as_blob()?)?;
                list.objects.push(entry.metadata(key.parse()?));
            }
            Ok(list)
        })
    }
}

fn decode(entry: &[u8]) -> Result<IndexEntry, BoxError> {
    Ok(serde_json::from_slice(entry)?)
}

#[cfg(test)]
mod tests {
    use blcks_encryption::Secret;
    use tempfile::TempDir;

    use super::*;

    /// Migrations that were released must never change, because they are not applied again. So only new
    /// ones can be added here.
    #[test]
    fn migrations_never_change() {
        let directory = TempDir::new().unwrap();
        let key = StorageKey::derive(&Secret::new("0123456789abcdef".repeat(2)).unwrap());
        let index = ObjectIndex::open(&directory.path().join("index.db"), &[key]).unwrap();
        let applied = index.0.read(|connection| {
            let mut select = connection.prepare(
                "SELECT 'V' || version || '__' || name, checksum FROM refinery_schema_history
                 ORDER BY version",
            )?;
            let rows = select.query_map([], |row| Ok((row.get(0)?, row.get(1)?)))?;
            Ok(rows.collect::<Result<Vec<(String, String)>, _>>()?)
        });
        let expected = [("V1__create_objects", "336895420114186948")];
        let expected = expected.map(|(name, checksum)| (name.to_string(), checksum.to_string()));
        assert_eq!(applied.unwrap(), expected);

        let directory = concat!(env!("CARGO_MANIFEST_DIR"), "/migrations");
        let files = std::fs::read_dir(directory).unwrap().count();
        assert_eq!(files, MIGRATIONS.len(), "a file is not used");
    }
}
