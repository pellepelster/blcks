//! Access to the pairs whose keys start the same.

use std::collections::BTreeMap;
use std::io;

use crate::{KeyValueStore, WriteError};

/// Entries with names, each with its own key, so that changes of different ones at the same time do not get
/// lost. Reads them as this node knows them, which can lag behind the leader. A change returns once a majority
/// has stored it.
pub struct KeyValueList {
    store: KeyValueStore,
    /// What the keys of all entries start with.
    prefix: String,
}

impl KeyValueList {
    pub(super) fn new(store: KeyValueStore, prefix: String) -> Self {
        Self { store, prefix }
    }

    /// All values, by the names of the entries.
    pub async fn list(&self) -> io::Result<BTreeMap<String, String>> {
        let pairs = self.store.list(self.prefix.clone()).await?.into_iter();
        Ok(pairs
            .map(|(key, value)| (key[self.prefix.len()..].to_string(), value))
            .collect())
    }

    pub async fn get(&self, name: &str) -> io::Result<Option<String>> {
        self.store.get(self.key(name)).await
    }

    /// See [`KeyValueStore::add`].
    pub async fn add(&self, name: &str, value: String) -> Result<(), WriteError> {
        self.store.add(self.key(name), value).await
    }

    /// Adds an entry, or overwrites it.
    pub async fn set(&self, name: &str, value: String) -> Result<(), WriteError> {
        self.store.set(self.key(name), value).await
    }

    /// See [`KeyValueStore::replace`].
    pub async fn replace(
        &self,
        name: &str,
        expected: Option<String>,
        value: String,
    ) -> Result<(), WriteError> {
        self.store.replace(self.key(name), expected, value).await
    }

    /// See [`KeyValueStore::update_existing`].
    pub async fn update_existing(
        &self,
        name: &str,
        change: impl Fn(&str) -> Result<String, String>,
    ) -> Result<bool, WriteError> {
        self.store.update_existing(self.key(name), change).await
    }

    /// Also succeeds if there is no such entry, because this node possibly does not know it yet.
    pub async fn delete(&self, name: &str) -> Result<(), WriteError> {
        self.store.delete(self.key(name)).await
    }

    /// The whole key of an entry.
    pub fn key(&self, name: &str) -> String {
        format!("{}{name}", self.prefix)
    }
}
