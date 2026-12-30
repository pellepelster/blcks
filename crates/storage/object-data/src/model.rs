//! What is stored about an object (CODE-2): with its content, which is enough to find out its key, and in the index.

use std::io;
use std::time::SystemTime;

use blcks_encryption::envelope::invalid_data;
use serde::{Deserialize, Serialize};

use uuid::Uuid;

use crate::constants::FORMAT;
use crate::{ObjectKey, ObjectMetadata};

#[derive(Clone, Serialize, Deserialize)]
pub(crate) struct StoredMetadata {
    pub(crate) key: String,
    pub(crate) size: u64,
    pub(crate) last_modified: SystemTime,
    /// Higher than the one of the object that was replaced.
    pub(crate) version: u64,
}

#[derive(Serialize, Deserialize)]
struct WithFormat {
    format: u32,
    #[serde(flatten)]
    metadata: StoredMetadata,
}

impl StoredMetadata {
    pub(crate) fn encode(&self) -> io::Result<Vec<u8>> {
        Ok(serde_json::to_vec(&WithFormat {
            format: FORMAT,
            metadata: self.clone(),
        })?)
    }

    pub(crate) fn decode(content: &[u8]) -> io::Result<Self> {
        let stored: WithFormat = serde_json::from_slice(content)?;
        if stored.format != FORMAT {
            return Err(invalid_data(
                "the metadata of the object is from a newer version",
            ));
        }
        Ok(stored.metadata)
    }
}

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

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn does_not_guess_the_metadata_of_a_newer_version() {
        let metadata = StoredMetadata {
            key: "a".to_string(),
            size: 1,
            last_modified: SystemTime::UNIX_EPOCH,
            version: 2,
        };
        let encoded = metadata.encode().unwrap();
        let decoded = StoredMetadata::decode(&encoded).unwrap();
        assert_eq!((&*decoded.key, decoded.size, decoded.version), ("a", 1, 2));

        let newer = String::from_utf8(encoded).unwrap();
        let newer = newer.replace(r#""format":1"#, r#""format":2"#);
        let error = StoredMetadata::decode(newer.as_bytes()).err().unwrap();
        assert!(error.to_string().contains("newer version"), "{error}");
    }
}
