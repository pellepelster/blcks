//! What is stored with the content of an object. It is enough to find out its key.

use std::io;
use std::time::SystemTime;

use blcks_core::storage::envelope::invalid_data;
use serde::{Deserialize, Serialize};

const FORMAT: u32 = 1;

#[derive(Clone, Serialize, Deserialize)]
pub struct StoredMetadata {
    pub key: String,
    pub size: u64,
    pub last_modified: SystemTime,
    /// Higher than the one of the object that was replaced.
    pub version: u64,
}

#[derive(Serialize, Deserialize)]
struct WithFormat {
    format: u32,
    #[serde(flatten)]
    metadata: StoredMetadata,
}

impl StoredMetadata {
    pub fn encode(&self) -> io::Result<Vec<u8>> {
        Ok(serde_json::to_vec(&WithFormat {
            format: FORMAT,
            metadata: self.clone(),
        })?)
    }

    pub fn decode(content: &[u8]) -> io::Result<Self> {
        let stored: WithFormat = serde_json::from_slice(content)?;
        if stored.format != FORMAT {
            return Err(invalid_data(
                "the metadata of the object is from a newer version",
            ));
        }
        Ok(stored.metadata)
    }
}
