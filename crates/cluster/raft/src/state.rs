//! What is replicated.

use std::fmt;

use blcks_module::BoxError;
use rusqlite::Transaction;
use serde::de::DeserializeOwned;
use serde::{Deserialize, Serialize};
use serde_json::value::RawValue;

/// The data that is the same on all nodes, in the same database as the Raft log.
///
/// Raft can not continue after an error. The same changes have to lead to the same data on each node.
pub trait ReplicatedState: Send + Sync + 'static {
    /// Creates the tables of a new database. The names `log` and `meta` are already in use.
    fn schema(&self) -> &'static str;

    /// Applying the same change twice must have no further effect. If there is no space for it, it must
    /// change nothing.
    fn apply(&self, transaction: &Transaction, change: &Payload) -> Result<Outcome, BoxError>;

    /// All data, in the form that `restore` needs.
    fn snapshot(&self, transaction: &Transaction) -> Result<Payload, BoxError>;

    /// Replaces all data.
    fn restore(&self, transaction: &Transaction, snapshot: &Payload) -> Result<(), BoxError>;
}

/// What became of a change. The same on all nodes, because they apply it to the same data.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub enum Outcome {
    Applied,
    /// The data would have become larger than this limit, in bytes.
    Full {
        limit: u64,
    },
}

/// A change or a snapshot. It is JSON, but only the replicated state knows its content.
#[derive(Clone, Serialize, Deserialize)]
#[serde(transparent)]
pub struct Payload(Box<RawValue>);

impl Payload {
    pub fn new(content: &impl Serialize) -> Result<Self, BoxError> {
        Ok(Self(serde_json::value::to_raw_value(content)?))
    }

    pub fn parse<T: DeserializeOwned>(&self) -> Result<T, BoxError> {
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
