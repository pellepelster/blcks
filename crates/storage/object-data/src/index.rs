//! Finds and lists objects by key, without reading their metadata files.
//!
//! It contains nothing that is not in the metadata files too, so it can be generated from them.

use std::collections::BTreeMap;
use std::path::Path;
use std::time::SystemTime;

use blcks_database_sqlite::{EncryptedDatabase, Schema};
use blcks_encryption::envelope::StorageKey;
use blcks_module::BoxError;
use serde::{Deserialize, Serialize};
use uuid::Uuid;

use super::metadata::StoredMetadata;
use super::{ObjectKey, ObjectList, ObjectMetadata};

/// An index with another version is generated again.
const SCHEMA: Schema = Schema {
    version: 1,
    // Without row IDs, everything is part of the table. So damages are found by reading it.
    tables: "
        CREATE TABLE objects (key TEXT PRIMARY KEY, entry BLOB NOT NULL) STRICT, WITHOUT ROWID;
    ",
};

#[derive(Clone, PartialEq, Serialize, Deserialize)]
pub struct IndexEntry {
    /// The name of the files.
    pub id: Uuid,
    pub size: u64,
    pub last_modified: SystemTime,
    pub version: u64,
}

impl IndexEntry {
    pub fn new(id: Uuid, metadata: &StoredMetadata) -> Self {
        Self {
            id,
            size: metadata.size,
            last_modified: metadata.last_modified,
            version: metadata.version,
        }
    }

    pub fn metadata(&self, key: ObjectKey) -> ObjectMetadata {
        ObjectMetadata {
            key,
            size: self.size,
            last_modified: self.last_modified,
        }
    }
}

pub struct ObjectIndex(EncryptedDatabase);

impl ObjectIndex {
    /// Opens the index, or creates an empty one.
    pub fn open(path: &Path, storage_keys: &[StorageKey]) -> Result<Self, BoxError> {
        let database = EncryptedDatabase::open(path, storage_keys, &SCHEMA)?;
        Ok(Self(database))
    }

    /// Uses the first storage key from now on, the others are only used to decrypt the data key.
    pub fn change_storage_key(&self, storage_keys: &[StorageKey]) -> Result<(), BoxError> {
        Ok(self.0.change_key(storage_keys)?)
    }

    pub fn all(&self) -> Result<BTreeMap<String, IndexEntry>, BoxError> {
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

    pub fn get(&self, key: &ObjectKey) -> Result<Option<IndexEntry>, BoxError> {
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
    pub fn change<'a>(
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

    pub fn list(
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
