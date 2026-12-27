//! How changes and snapshots are passed on.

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
