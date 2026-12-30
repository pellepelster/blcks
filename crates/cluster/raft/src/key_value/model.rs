//! Changes and snapshots, and how they are passed on (CODE-2).

use std::collections::BTreeMap;
use std::fmt;

use blcks_module::BoxError;
use serde::de::DeserializeOwned;
use serde::{Deserialize, Serialize};
use serde_json::value::RawValue;

/// A change or a snapshot. It is JSON, but only the key-value pairs know its content.
#[derive(Clone, Serialize, Deserialize)]
#[serde(transparent)]
pub struct Payload(Box<RawValue>);

impl Payload {
    pub(crate) fn new(content: &impl Serialize) -> Result<Self, BoxError> {
        Ok(Self(serde_json::value::to_raw_value(content)?))
    }

    pub(crate) fn parse<T: DeserializeOwned>(&self) -> Result<T, BoxError> {
        Ok(serde_json::from_str(self.0.get())?)
    }

    /// In bytes.
    pub(crate) fn size(&self) -> usize {
        self.0.get().len()
    }
}

/// Without the content, because errors and logs can contain this.
impl fmt::Display for Payload {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "{} bytes", self.size())
    }
}

impl fmt::Debug for Payload {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "Payload({self})")
    }
}

#[derive(Serialize, Deserialize)]
pub(crate) enum Command {
    Set {
        key: String,
        value: String,
    },
    Delete {
        key: String,
    },
    /// Sets the value only if it is still the expected one, `None` if there was no such key.
    Replace {
        key: String,
        expected: Option<String>,
        value: String,
    },
}

/// The only part of a snapshot that must never change.
#[derive(Deserialize)]
pub(crate) struct AnySnapshot {
    pub(crate) version: u32,
}

#[derive(Serialize, Deserialize)]
pub(crate) struct Snapshot {
    pub(crate) version: u32,
    pub(crate) pairs: BTreeMap<String, String>,
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn does_not_show_its_content() {
        let payload = Payload::new(&"stored").unwrap();
        assert_eq!(payload.parse::<String>().unwrap(), "stored");
        assert_eq!(format!("{payload} {payload:?}"), "8 bytes Payload(8 bytes)");
    }
}
