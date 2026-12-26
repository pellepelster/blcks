//! Persistent state of a node: its identity, the Raft log, and the replicated data.

mod log;
mod state_machine;

use std::io;
use std::sync::Arc;

use blcks_core::storage::run_blocking;
use blcks_database_sqlite::EncryptedDatabase;
use blcks_encryption::envelope::StorageKey;
use blcks_module_api::{BoxError, ControllerDataDirectory};
use rusqlite::{Connection, OptionalExtension, Transaction};
use serde::Serialize;
use serde::de::DeserializeOwned;
use uuid::Uuid;

use crate::ID;
use crate::model::RaftId;

/// The name of the database.
const DATABASE: &str = "blcks";

const SCHEMA: &str = "
    CREATE TABLE log (id INTEGER PRIMARY KEY, entry BLOB NOT NULL) STRICT;
    CREATE TABLE data (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL) STRICT;
    CREATE TABLE meta (key TEXT PRIMARY KEY NOT NULL, value BLOB NOT NULL) STRICT;
";

// Keys of the meta table
const RAFT_ID: &str = "node_id";
const CLUSTER_ID: &str = "cluster_id";
const VOTE: &str = "vote";
const LAST_PURGED: &str = "last_purged";
const LAST_APPLIED: &str = "last_applied";
const LAST_MEMBERSHIP: &str = "last_membership";
const SNAPSHOT: &str = "snapshot";

#[derive(Clone)]
pub struct Storage(Arc<EncryptedDatabase>);

impl Storage {
    pub fn open(directory: &ControllerDataDirectory, key: &StorageKey) -> Result<Self, BoxError> {
        Self::open_with(directory, std::slice::from_ref(key))
    }

    /// The first key is used for a new database, all others only to open an existing one.
    pub fn open_with(
        directory: &ControllerDataDirectory,
        keys: &[StorageKey],
    ) -> Result<Self, BoxError> {
        let path = directory.database(ID, DATABASE);
        let database = EncryptedDatabase::open(&path, keys, SCHEMA)?;
        Ok(Self(Arc::new(database)))
    }

    pub fn exists(directory: &ControllerDataDirectory) -> io::Result<bool> {
        EncryptedDatabase::exists(&directory.database(ID, DATABASE))
    }

    /// Uses the first key from now on, the others are only used to decrypt the data key.
    pub async fn change_storage_key(&self, keys: &[StorageKey]) -> io::Result<()> {
        let (database, keys) = (self.0.clone(), keys.to_vec());
        run_blocking(move || Ok(database.change_key(&keys)?)).await
    }

    /// The ID is generated on first use, and stays the same from then on.
    pub async fn raft_id(&self) -> io::Result<RaftId> {
        self.write(|transaction| {
            if let Some(id) = get_meta(transaction, RAFT_ID)? {
                return Ok(id);
            }
            let id = Uuid::new_v4().as_u128() as u64;
            set_meta(transaction, RAFT_ID, &id)?;
            Ok(id)
        })
        .await
    }

    /// Whether this node has received anything from its cluster, or has started it. Only then it knows
    /// the other members. The ID of the cluster is not enough, because it is stored before that.
    pub async fn has_joined(&self) -> io::Result<bool> {
        self.read(|connection| {
            // The log can be empty after a snapshot was installed.
            let mut select = connection.prepare_cached(
                "SELECT EXISTS (SELECT 1 FROM log) OR EXISTS (SELECT 1 FROM meta WHERE key = ?1)",
            )?;
            Ok(select.query_row([LAST_APPLIED], |row| row.get(0))?)
        })
        .await
    }

    pub async fn cluster_id(&self) -> io::Result<Option<Uuid>> {
        self.read_meta(CLUSTER_ID).await
    }

    pub async fn set_cluster_id(&self, id: Uuid) -> io::Result<()> {
        self.write(move |transaction| set_meta(transaction, CLUSTER_ID, &id))
            .await
    }

    pub async fn get(&self, key: String) -> io::Result<Option<String>> {
        self.read(move |connection| {
            let mut select = connection.prepare_cached("SELECT value FROM data WHERE key = ?1")?;
            Ok(select.query_row([key], |row| row.get(0)).optional()?)
        })
        .await
    }

    /// To damage it.
    #[cfg(test)]
    pub(crate) async fn execute(&self, sql: &'static str) {
        self.write(|transaction| Ok(transaction.execute_batch(sql)?))
            .await
            .unwrap();
    }

    async fn read_meta<T: DeserializeOwned + Send + 'static>(
        &self,
        key: &'static str,
    ) -> io::Result<Option<T>> {
        self.read(move |connection| get_meta(connection, key)).await
    }

    async fn read<T: Send + 'static>(
        &self,
        action: impl FnOnce(&Connection) -> Result<T, BoxError> + Send + 'static,
    ) -> io::Result<T> {
        let database = self.0.clone();
        run_blocking(move || database.read(action)).await
    }

    /// Everything the action does is on disk once this returns, or nothing in case of an error.
    async fn write<T: Send + 'static>(
        &self,
        action: impl FnOnce(&Transaction) -> Result<T, BoxError> + Send + 'static,
    ) -> io::Result<T> {
        let database = self.0.clone();
        run_blocking(move || database.write(action)).await
    }
}

fn get_meta<T: DeserializeOwned>(
    connection: &Connection,
    key: &str,
) -> Result<Option<T>, BoxError> {
    let mut select = connection.prepare_cached("SELECT value FROM meta WHERE key = ?1")?;
    let mut rows = select.query([key])?;
    match rows.next()? {
        Some(row) => Ok(Some(serde_json::from_slice(row.get_ref(0)?.as_blob()?)?)),
        None => Ok(None),
    }
}

fn set_meta(transaction: &Transaction, key: &str, value: &impl Serialize) -> Result<(), BoxError> {
    let value = serde_json::to_vec(value)?;
    transaction
        .prepare_cached("INSERT OR REPLACE INTO meta (key, value) VALUES (?1, ?2)")?
        .execute((key, value))?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use blcks_encryption::secret::Secret;
    use openraft::StorageError;
    use openraft::testing::log::{StoreBuilder, Suite};
    use tempfile::TempDir;

    use super::*;
    use crate::model::TypeConfig;

    fn key() -> StorageKey {
        StorageKey::derive(&Secret::new("0123456789abcdef".repeat(2)).unwrap())
    }

    #[tokio::test]
    async fn module_4_uses_the_directory_of_the_module() {
        let root = TempDir::new().unwrap();
        let directory = ControllerDataDirectory::new(root.path().join("data"));
        assert!(!Storage::exists(&directory).unwrap());
        let storage = Storage::open(&directory, &key()).unwrap();
        assert!(Storage::exists(&directory).unwrap());
        assert!(root.path().join("data/modules/cluster/blcks.db").is_file());
        let id = storage.raft_id().await.unwrap();

        let new = StorageKey::derive(&Secret::new("fedcba9876543210".repeat(2)).unwrap());
        let keys = [new.clone(), key()];
        storage.change_storage_key(&keys).await.unwrap();
        assert_eq!(storage.raft_id().await.unwrap(), id);
        drop(storage);
        assert!(Storage::open(&directory, &key()).is_err());
        let storage = Storage::open(&directory, &new).unwrap();
        assert_eq!(storage.raft_id().await.unwrap(), id);
    }

    #[tokio::test]
    async fn has_only_joined_with_data_of_the_cluster() {
        for sql in [
            "INSERT INTO log (id, entry) VALUES (0, x'00')",
            "INSERT INTO meta (key, value) VALUES ('last_applied', x'00')",
        ] {
            let directory = TempDir::new().unwrap();
            let directory = ControllerDataDirectory::new(directory.path());
            let storage = Storage::open(&directory, &key()).unwrap();
            storage.raft_id().await.unwrap();
            storage.set_cluster_id(Uuid::new_v4()).await.unwrap();
            assert!(!storage.has_joined().await.unwrap());
            storage.execute(sql).await;
            assert!(storage.has_joined().await.unwrap());
        }
    }

    struct Builder;

    impl StoreBuilder<TypeConfig, Storage, Storage, TempDir> for Builder {
        async fn build(&self) -> Result<(TempDir, Storage, Storage), StorageError<TypeConfig>> {
            let directory = TempDir::new().unwrap();
            let storage =
                Storage::open(&ControllerDataDirectory::new(directory.path()), &key()).unwrap();
            Ok((directory, storage.clone(), storage))
        }
    }

    #[tokio::test]
    async fn passes_the_openraft_storage_tests() {
        Suite::test_all(Builder).await.unwrap();
    }

    #[tokio::test]
    async fn keeps_the_raft_id() {
        let directory = TempDir::new().unwrap();
        let id = Storage::open(&ControllerDataDirectory::new(directory.path()), &key())
            .unwrap()
            .raft_id()
            .await
            .unwrap();
        let reopened =
            Storage::open(&ControllerDataDirectory::new(directory.path()), &key()).unwrap();
        assert_eq!(reopened.raft_id().await.unwrap(), id);

        let files: Vec<_> = std::fs::read_dir(directory.path())
            .unwrap()
            .map(|entry| entry.unwrap().file_name())
            .collect();
        assert_eq!(files, ["modules"]);
    }
}
