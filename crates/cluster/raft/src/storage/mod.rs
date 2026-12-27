//! Persistent state of a node: its identity, the Raft log, and the replicated data.

mod log;
mod state_machine;

use std::io;
use std::path::Path;
use std::sync::Arc;

use blcks_core::storage::run_blocking;
use blcks_database_sqlite::{EncryptedDatabase, Migration, migration};
use blcks_encryption::envelope::StorageKey;
use blcks_module::BoxError;
use rusqlite::{Connection, Transaction};
use serde::Serialize;
use serde::de::DeserializeOwned;
use uuid::Uuid;

use crate::model::RaftId;

/// The log and the key-value pairs are in the same database, so that a change is stored together with the
/// information that it was applied.
///
/// A new one is also needed if the format of the JSON in the tables changes. Each node applies it at
/// another time, so it can change how something is stored, but not what it means.
pub(crate) const MIGRATIONS: &[Migration] = &[migration!("V1__create_tables")];

// Keys of the meta table
const RAFT_ID: &str = "raft_id";
const CLUSTER_ID: &str = "cluster_id";
const VOTE: &str = "vote";
const LAST_PURGED: &str = "last_purged";
const LAST_APPLIED: &str = "last_applied";
const LAST_MEMBERSHIP: &str = "last_membership";
const SNAPSHOT: &str = "snapshot";

#[derive(Clone)]
pub struct Storage {
    database: Arc<EncryptedDatabase>,
}

impl Storage {
    /// The first key is used for a new database, all others only to open an existing one.
    pub fn open(path: &Path, keys: &[StorageKey]) -> Result<Self, BoxError> {
        let database = EncryptedDatabase::open(path, keys, MIGRATIONS)?;
        Ok(Self {
            database: Arc::new(database),
        })
    }

    pub fn exists(path: &Path) -> io::Result<bool> {
        EncryptedDatabase::exists(path)
    }

    /// Uses the first key from now on, the others are only used to decrypt the data key.
    pub async fn change_storage_key(&self, keys: &[StorageKey]) -> io::Result<()> {
        let (database, keys) = (self.database.clone(), keys.to_vec());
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

    pub(crate) async fn read<T: Send + 'static>(
        &self,
        action: impl FnOnce(&Connection) -> Result<T, BoxError> + Send + 'static,
    ) -> io::Result<T> {
        let database = self.database.clone();
        run_blocking(move || database.read(action)).await
    }

    /// Everything the action does is on disk once this returns, or nothing in case of an error.
    async fn write<T: Send + 'static>(
        &self,
        action: impl FnOnce(&Transaction) -> Result<T, BoxError> + Send + 'static,
    ) -> io::Result<T> {
        let database = self.database.clone();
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
    use openraft::alias::{EntryOf, LogIdOf, StoredMembershipOf, VoteOf};
    use openraft::testing::log::{StoreBuilder, Suite};
    use tempfile::TempDir;

    use super::state_machine::StoredSnapshot;
    use super::*;
    use crate::model::TypeConfig;

    fn open(directory: &TempDir) -> Storage {
        let secret = Secret::new("0123456789abcdef".repeat(2)).unwrap();
        let path = directory.path().join("a.db");
        Storage::open(&path, &[StorageKey::derive(&secret)]).unwrap()
    }

    #[tokio::test]
    async fn has_only_joined_with_data_of_the_cluster() {
        for sql in [
            "INSERT INTO log (id, entry) VALUES (0, x'00')",
            "INSERT INTO meta (key, value) VALUES ('last_applied', x'00')",
        ] {
            let directory = TempDir::new().unwrap();
            let storage = open(&directory);
            storage.raft_id().await.unwrap();
            storage.set_cluster_id(Uuid::new_v4()).await.unwrap();
            assert!(!storage.has_joined().await.unwrap());
            storage.execute(sql).await;
            assert!(storage.has_joined().await.unwrap());
        }
    }

    /// Migrations that were released must never change, because they are not applied again. So only new
    /// ones can be added here.
    #[tokio::test]
    async fn migrations_never_change() {
        let directory = TempDir::new().unwrap();
        let storage = open(&directory);
        let applied: Vec<(String, String)> = storage
            .read(|connection| {
                let mut select = connection.prepare(
                    "SELECT 'V' || version || '__' || name, checksum FROM refinery_schema_history
                     ORDER BY version",
                )?;
                let rows = select.query_map([], |row| Ok((row.get(0)?, row.get(1)?)))?;
                Ok(rows.collect::<Result<_, _>>()?)
            })
            .await
            .unwrap();
        let expected = [("V1__create_tables", "16005783050466112113")];
        assert_eq!(
            applied,
            expected.map(|(n, c)| (n.to_string(), c.to_string()))
        );

        let directory = concat!(env!("CARGO_MANIFEST_DIR"), "/migrations");
        let files = std::fs::read_dir(directory).unwrap().count();
        assert_eq!(files, MIGRATIONS.len(), "a file is not used");
    }

    fn assert_format<T: Serialize + DeserializeOwned>(json: &str) {
        let parsed: T = serde_json::from_str(json).unwrap();
        assert_eq!(serde_json::to_string(&parsed).unwrap(), json);
    }

    /// If this fails, possibly after an update of Openraft, the database needs a migration. The messages
    /// between nodes contain the same types, so they need a new version.
    #[test]
    fn everything_stored_has_a_fixed_format() {
        let log_id = r#"{"leader_id":{"term":1,"node_id":7},"index":3}"#;
        let members = concat!(
            r#"{"configs":[[7,8]],"nodes":{"7":{"node_id":"a","address":"127.0.0.1:8080"},"#,
            r#""8":{"node_id":"b","address":null}}}"#
        );
        let membership = format!(r#"{{"log_id":{log_id},"membership":{members}}}"#);
        for payload in [
            r#""Blank""#,
            r#"{"Normal":{"Set":{"key":"a","value":"1"}}}"#,
            &format!(r#"{{"Membership":{members}}}"#),
        ] {
            let entry = format!(r#"{{"log_id":{log_id},"payload":{payload}}}"#);
            assert_format::<EntryOf<TypeConfig>>(&entry);
        }
        let vote = r#"{"leader_id":{"term":1,"node_id":7},"committed":true}"#;
        assert_format::<VoteOf<TypeConfig>>(vote);
        // The one that was applied last, and the last one that was deleted.
        assert_format::<LogIdOf<TypeConfig>>(log_id);
        assert_format::<StoredMembershipOf<TypeConfig>>(&membership);
        let meta = format!(
            r#"{{"last_log_id":{log_id},"last_membership":{membership},"snapshot_id":""}}"#
        );
        assert_format::<StoredSnapshot>(&format!(
            r#"{{"meta":{meta},"data":{{"version":1,"pairs":{{"a":"1"}}}}}}"#
        ));
        assert_format::<RaftId>("7");
        assert_format::<Uuid>(r#""67e55044-10b1-426f-9247-bb680e5fe0c8""#);
    }

    struct Builder;

    impl StoreBuilder<TypeConfig, Storage, Storage, TempDir> for Builder {
        async fn build(&self) -> Result<(TempDir, Storage, Storage), StorageError<TypeConfig>> {
            let directory = TempDir::new().unwrap();
            let storage = open(&directory);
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
        let id = open(&directory).raft_id().await.unwrap();
        assert_eq!(open(&directory).raft_id().await.unwrap(), id);
    }
}
