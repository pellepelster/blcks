//! Objects, which are accessed by their key, and have metadata.

use std::fmt;
use std::str::FromStr;
use std::time::SystemTime;

/// Up to 1024 bytes of text, where `/` has no special meaning.
#[derive(Clone, Debug, PartialEq, Eq, Hash, PartialOrd, Ord)]
pub struct ObjectKey(String);

impl ObjectKey {
    const MAX_LENGTH: usize = 1024;

    pub fn as_str(&self) -> &str {
        &self.0
    }
}

impl FromStr for ObjectKey {
    type Err = &'static str;

    fn from_str(value: &str) -> Result<Self, Self::Err> {
        if value.is_empty() || value.len() > Self::MAX_LENGTH {
            return Err("object keys need to have 1 to 1024 bytes");
        }
        Ok(Self(value.to_string()))
    }
}

impl fmt::Display for ObjectKey {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        self.0.fmt(f)
    }
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct ObjectMetadata {
    pub key: ObjectKey,
    pub size: u64,
    pub last_modified: SystemTime,
}

pub struct Object<C> {
    pub metadata: ObjectMetadata,
    pub content: C,
}

#[derive(Debug)]
pub struct ObjectList {
    pub objects: Vec<ObjectMetadata>,
    /// Whether there are more objects after these.
    pub is_truncated: bool,
}
