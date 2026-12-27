//! An SQLite database, whose files are encrypted by SQLCipher.
//!
//! The key of a database is a random data key that never changes. It is stored in a file next to the
//! database, encrypted with the key derived from the secret (DATA-2). Without it, the database can
//! not be read anymore.
//!
//! Nothing else uses the files of a database (DATA-3).

// One of the two parts that can use the disk (DATA-3).
#![allow(clippy::disallowed_methods, clippy::disallowed_types)]

mod connection;
mod key_file;

use std::ffi::OsString;
use std::fs;
use std::io;
use std::path::{Path, PathBuf};
use std::sync::{Mutex, MutexGuard, PoisonError};

use blcks_core::storage::private_files::{
    create_file, create_parent, remove_file, remove_temporary,
};
use blcks_encryption::envelope::StorageKey;
use blcks_encryption::key::Key;
use blcks_module::BoxError;
use rusqlite::{Connection, Transaction, TransactionBehavior};

use self::connection::{check_pages, connect, damaged, describe, describe_any, open_file, prepare};

/// The size of the smallest database.
const PAGE: u64 = 4096;

/// Where SQLite stores the version of the schema.
const VERSION: &str = "user_version";

/// What a database contains.
pub struct Schema<'a> {
    /// Has to be increased whenever the tables, or the format of their content, change. 0 is a database
    /// without a version.
    pub version: i32,
    /// Creates the tables of a new database.
    pub tables: &'a str,
}

/// Its files are locked until it is dropped.
pub struct EncryptedDatabase {
    path: PathBuf,
    /// There is only one, because it is the only one that can use the files.
    connection: Mutex<Connection>,
}

impl EncryptedDatabase {
    /// Opens the database, or creates it with the first key and the tables of the schema. Creates its
    /// directory if it is missing. Fails if another process uses it, if it has another version or
    /// other tables, or if only its key is left.
    pub fn open(path: &Path, keys: &[StorageKey], schema: &Schema) -> Result<Self, BoxError> {
        create_parent(path)?;
        let data_key = if path.try_exists()? {
            // SQLite would use some of them as a new database.
            if fs::metadata(path)?.len() < PAGE {
                return Err(damaged());
            }
            // Creating it could have been interrupted.
            key_file::finish_creation(path)?;
            key_file::read(path, keys)?.0
        } else {
            create(path, keys, schema)?
        };
        let connection = connect(path, &data_key).map_err(describe)?;
        let database = Self {
            path: path.to_path_buf(),
            connection: Mutex::new(connection),
        };
        // Locks the files, and fails now if the content can not be decrypted.
        database.write(|_| Ok(()))?;
        database.check_schema(schema)?;
        // No other process can create it anymore, so nothing uses them.
        if let Err(error) = remove_temporary(path) {
            eprintln!("could not delete temporary files of a database: {error}");
        }
        Ok(database)
    }

    /// Also true if the database was lost, and only its key is left.
    pub fn exists(path: &Path) -> io::Result<bool> {
        Ok(path.try_exists()? || key_file::path_of(path).try_exists()?)
    }

    /// Anything else would only lead to errors later, when it is used.
    fn check_schema(&self, schema: &Schema) -> Result<(), BoxError> {
        let version = self.read(|connection| {
            Ok(connection.pragma_query_value(None, VERSION, |row| row.get::<_, i32>(0))?)
        })?;
        if version > schema.version {
            return Err("the database was created by a newer version of blcks".into());
        }
        // Finds tables that were changed without a new version.
        let expected = Connection::open_in_memory()?;
        expected.execute_batch(schema.tables)?;
        if version < schema.version || self.read(tables)? != tables(&expected)? {
            return Err("the database was created by an incompatible version".into());
        }
        Ok(())
    }

    /// Deletes all files of a database that is not open.
    pub fn remove(path: &Path) -> io::Result<()> {
        // SQLite would add a log that is left over to a new database.
        remove_file(&log_path(path))?;
        remove_file(path)?;
        key_file::remove(path)?;
        remove_temporary(path)
    }

    /// Fails if the action changes something.
    pub fn read<T>(
        &self,
        action: impl FnOnce(&Connection) -> Result<T, BoxError>,
    ) -> Result<T, BoxError> {
        let connection = self.lock();
        prepare(&connection, true).map_err(describe)?;
        let result = action(&connection);
        check_pages(&connection)?;
        result.map_err(describe_any)
    }

    /// Everything the action does is on disk once this returns, or nothing in case of an error.
    pub fn write<T>(
        &self,
        action: impl FnOnce(&Transaction) -> Result<T, BoxError>,
    ) -> Result<T, BoxError> {
        let mut connection = self.lock();
        prepare(&connection, false).map_err(describe)?;
        let transaction = connection
            .transaction_with_behavior(TransactionBehavior::Immediate)
            .map_err(describe)?;
        // Otherwise the transaction is rolled back when it is dropped.
        let result = action(&transaction);
        check_pages(&transaction)?;
        let result = result.map_err(describe_any)?;
        transaction.commit().map_err(describe)?;
        Ok(result)
    }

    /// Uses the first key from now on, the others are only used to decrypt the data key. The content
    /// does not change. One of the keys works at any time, also if this is interrupted.
    pub fn change_key(&self, keys: &[StorageKey]) -> io::Result<()> {
        // Only one change at a time.
        let _connection = self.lock();
        key_file::change_key(&self.path, keys)
    }

    fn lock(&self) -> MutexGuard<'_, Connection> {
        let connection = self.connection.lock();
        connection.unwrap_or_else(PoisonError::into_inner)
    }
}

/// Contains the latest changes until they are moved to the database, e.g. when it is closed.
fn log_path(path: &Path) -> PathBuf {
    let mut path = OsString::from(path);
    path.push("-wal");
    path.into()
}

/// The database only appears at the path once it is complete, and never without its key.
fn create(path: &Path, keys: &[StorageKey], schema: &Schema) -> Result<Key, BoxError> {
    if log_path(path).try_exists()? {
        return Err("the database is missing, but not its log".into());
    }
    let key_path = key_file::path_of(path);
    if key_path.try_exists()? {
        return Err(format!(
            "the database is missing, but not its key. Restore the database, or delete {} to start \
             without its data",
            key_path.display()
        )
        .into());
    }
    let data_key = key_file::create(path, keys)?;
    create_file(path, |_, temporary| {
        let connection = open_file(temporary, &data_key)?;
        // The file is not used if this is interrupted, so no other files are needed.
        connection.execute_batch(
            "PRAGMA journal_mode = OFF; PRAGMA synchronous = OFF; PRAGMA auto_vacuum = NONE;",
        )?;
        connection.execute_batch(schema.tables)?;
        connection.pragma_update(None, VERSION, schema.version)?;
        connection.close().map_err(|(_, error)| error)?;
        Ok(())
    })?;
    key_file::finish_creation(path)?;
    Ok(data_key)
}

/// The names of all tables and indexes, and how they were created.
fn tables(connection: &Connection) -> Result<Vec<(String, Option<String>)>, BoxError> {
    let mut select = connection.prepare("SELECT name, sql FROM sqlite_schema ORDER BY name")?;
    let rows = select.query_map([], |row| Ok((row.get(0)?, row.get(1)?)))?;
    Ok(rows.collect::<Result<_, _>>()?)
}

#[cfg(test)]
mod tests {
    use std::io::{BufRead, BufReader};
    use std::os::unix::fs::PermissionsExt;
    use std::process::{Command, Stdio};

    use blcks_encryption::secret::Secret;
    use rusqlite::OptionalExtension;
    use tempfile::TempDir;

    use super::*;

    const TABLES: &str = "CREATE TABLE items (id INTEGER PRIMARY KEY, value TEXT NOT NULL) STRICT;";
    const SCHEMA: Schema = Schema {
        version: 2,
        tables: TABLES,
    };
    const VALUE: &str = "a-value-that-must-not-be-readable";
    const PAGE: usize = super::PAGE as usize;

    fn key(secret: &str) -> StorageKey {
        StorageKey::derive(&Secret::new(secret.repeat(2)).unwrap())
    }

    fn test_key() -> StorageKey {
        key("0123456789abcdef")
    }

    fn open_with(path: &Path, key: &StorageKey) -> Result<EncryptedDatabase, BoxError> {
        EncryptedDatabase::open(path, std::slice::from_ref(key), &SCHEMA)
    }

    fn open(path: &Path) -> Result<EncryptedDatabase, BoxError> {
        open_with(path, &test_key())
    }

    fn error_of(result: Result<EncryptedDatabase, BoxError>) -> String {
        result.err().unwrap().to_string()
    }

    fn insert(database: &EncryptedDatabase, id: i64, value: &str) {
        let insert = "INSERT INTO items (id, value) VALUES (?1, ?2)";
        database
            .write(|t| Ok(t.execute(insert, (id, value))?))
            .unwrap();
    }

    fn try_get(database: &EncryptedDatabase, id: i64) -> Result<Option<String>, BoxError> {
        let select = "SELECT value FROM items WHERE id = ?1";
        database.read(|c| Ok(c.query_row(select, [id], |row| row.get(0)).optional()?))
    }

    fn get(database: &EncryptedDatabase, id: i64) -> Option<String> {
        try_get(database, id).unwrap()
    }

    fn database_path(directory: &TempDir) -> PathBuf {
        directory.path().join("test.db")
    }

    /// The names and contents of all files.
    fn files(directory: &TempDir) -> Vec<(String, Vec<u8>)> {
        let mut files: Vec<_> = fs::read_dir(directory.path())
            .unwrap()
            .map(|entry| entry.unwrap())
            .map(|e| {
                (
                    e.file_name().into_string().unwrap(),
                    fs::read(e.path()).unwrap(),
                )
            })
            .collect();
        files.sort();
        files
    }

    fn names(directory: &TempDir) -> Vec<String> {
        files(directory).into_iter().map(|(name, _)| name).collect()
    }

    fn assert_encrypted(directory: &TempDir, expected: &[&str]) {
        assert_eq!(names(directory), expected);
        for (name, content) in files(directory) {
            for text in [VALUE, "items", "SQLite"] {
                let found = content.windows(text.len()).any(|w| w == text.as_bytes());
                assert!(!found, "{name} contains {text}");
            }
            let path = directory.path().join(name);
            assert_eq!(
                fs::metadata(path).unwrap().permissions().mode() & 0o777,
                0o600
            );
        }
    }

    /// Files of this process that were deleted, but are still used.
    fn deleted_files() -> usize {
        fs::read_dir("/proc/self/fd")
            .unwrap()
            .filter_map(|file| fs::read_link(file.unwrap().path()).ok())
            .filter(|target| target.to_string_lossy().contains("etilqs"))
            .count()
    }

    #[test]
    fn data_2_stores_only_encrypted_data() {
        let directory = TempDir::new().unwrap();
        let path = database_path(&directory);
        let database = open(&path).unwrap();
        let open_files = ["test.db", "test.db-wal", "test.key"];
        for id in 0..500 {
            insert(&database, id, &format!("{VALUE}{}", "x".repeat(2000)));
        }
        assert_encrypted(&directory, &open_files);

        // More than fits into the cache, so that parts are written before the end.
        database
            .write(|transaction| {
                transaction.execute_batch("PRAGMA cache_size = 10;")?;
                transaction.execute("UPDATE items SET value = value || value", [])?;
                assert_encrypted(&directory, &open_files);
                let mut sort = transaction
                    .prepare("SELECT value FROM items ORDER BY substr(value, 50), id")?;
                let mut rows = sort.query([])?;
                rows.next()?.unwrap();
                assert_encrypted(&directory, &open_files);
                assert_eq!(deleted_files(), 0);
                Ok(())
            })
            .unwrap();
        drop(database);
        assert_encrypted(&directory, &["test.db", "test.key"]);
        assert!(get(&open(&path).unwrap(), 1).unwrap().starts_with(VALUE));
    }

    #[test]
    fn creates_and_removes_its_files() {
        let root = TempDir::new().unwrap();
        let path = root.path().join("a/b/test.db");
        assert!(!EncryptedDatabase::exists(&path).unwrap());
        drop(open(&path).unwrap());
        assert!(EncryptedDatabase::exists(&path).unwrap());
        for directory in ["a", "a/b"] {
            let mode = fs::metadata(root.path().join(directory)).unwrap();
            assert_eq!(mode.permissions().mode() & 0o777, 0o700);
        }
        for _ in 0..2 {
            EncryptedDatabase::remove(&path).unwrap();
            assert!(!EncryptedDatabase::exists(&path).unwrap());
        }
        assert_eq!(fs::read_dir(path.parent().unwrap()).unwrap().count(), 0);
    }

    #[test]
    fn uses_safe_settings() {
        let directory = TempDir::new().unwrap();
        let database = open(&database_path(&directory)).unwrap();
        for (name, expected) in [
            ("journal_mode", "wal"),
            ("locking_mode", "exclusive"),
            ("synchronous", "2"),
            ("temp_store", "2"),
            ("auto_vacuum", "0"),
            ("cipher_memory_security", "1"),
        ] {
            let value = database.read(|connection| {
                Ok(connection.query_row(&format!("PRAGMA {name}"), [], |row| {
                    Ok(match row.get_ref(0)? {
                        rusqlite::types::ValueRef::Integer(value) => value.to_string(),
                        value => value.as_str()?.to_string(),
                    })
                })?)
            });
            assert_eq!(value.unwrap(), expected, "{name}");
        }
    }

    #[test]
    fn rejects_a_different_secret() {
        let directory = TempDir::new().unwrap();
        let path = database_path(&directory);
        drop(open(&path).unwrap());
        let before = files(&directory);
        let other = open_with(&path, &key("fedcba9876543210X"));
        assert!(error_of(other).contains("different secret"));
        assert!(files(&directory) == before);
        open(&path).unwrap();
    }

    #[test]
    fn data_2_changes_only_the_encryption_of_the_data_key() {
        let directory = TempDir::new().unwrap();
        let path = database_path(&directory);
        let [first, second] = ["0123456789abcdef", "fedcba9876543210"].map(key);
        insert(&open(&path).unwrap(), 1, VALUE);
        let content = fs::read(&path).unwrap();
        // Left over from a crash
        fs::write(directory.path().join("test.tmp"), "incomplete").unwrap();
        for (old, new) in [(&first, &second), (&second, &first)] {
            // Again, as if it was interrupted before the rest of a rotation.
            for _ in 0..2 {
                let keys = [new.clone(), old.clone()];
                let database = EncryptedDatabase::open(&path, &keys, &SCHEMA).unwrap();
                database.change_key(&keys).unwrap();
                assert_eq!(get(&database, 1).as_deref(), Some(VALUE));
                drop(database);
                assert_eq!(names(&directory), ["test.db", "test.key"]);
                assert!(fs::read(&path).unwrap() == content);
            }
            assert!(error_of(open_with(&path, old)).contains("different secret"));
        }

        let database = open(&path).unwrap();
        let before = files(&directory);
        let unknown = [key("0123456789ABCDEF"), second];
        database.change_key(&unknown).unwrap_err();
        assert!(files(&directory) == before);
        assert_eq!(get(&database, 1).as_deref(), Some(VALUE));
    }

    #[test]
    fn can_be_used_while_the_key_changes() {
        let directory = TempDir::new().unwrap();
        let path = database_path(&directory);
        let [first, second] = ["0123456789abcdef", "fedcba9876543210"].map(key);
        let database = open(&path).unwrap();
        let orders = [
            [first.clone(), second.clone()],
            [second.clone(), first.clone()],
        ];
        std::thread::scope(|scope| {
            for keys in &orders {
                scope.spawn(|| (0..20).for_each(|_| database.change_key(keys).unwrap()));
            }
            (0..20).for_each(|id| insert(&database, id, VALUE));
        });
        database.change_key(&orders[1]).unwrap();
        drop(database);
        assert_eq!(names(&directory), ["test.db", "test.key"]);
        let database = open_with(&path, &second).unwrap();
        assert!((0..20).all(|id| get(&database, id).is_some()));
    }

    #[test]
    fn reading_changes_nothing() {
        let directory = TempDir::new().unwrap();
        let database = open(&database_path(&directory)).unwrap();
        let insert_one = "INSERT INTO items VALUES (1, 'x')";
        database
            .read(|connection| Ok(connection.execute(insert_one, [])?))
            .unwrap_err();
        assert_eq!(get(&database, 1), None);

        // A transaction that is not finished does not prevent the next one.
        database
            .read(|connection| Ok(connection.execute_batch("BEGIN")?))
            .unwrap();
        insert(&database, 1, VALUE);
        assert_eq!(get(&database, 1).as_deref(), Some(VALUE));
    }

    #[test]
    fn removes_temporary_files_of_a_crash() {
        let directory = TempDir::new().unwrap();
        let path = database_path(&directory);
        drop(open(&path).unwrap());
        let leave = || {
            for extension in ["6fa459ea-ee8a-4ca4-894e-db77e160355e.tmp", "tmp"] {
                fs::write(path.with_extension(extension), "incomplete").unwrap();
            }
        };
        leave();
        drop(open(&path).unwrap());
        assert_eq!(names(&directory), ["test.db", "test.key"]);
        leave();
        EncryptedDatabase::remove(&path).unwrap();
        assert!(names(&directory).is_empty());
    }

    #[test]
    fn undoes_a_failed_change() {
        let directory = TempDir::new().unwrap();
        let database = open(&database_path(&directory)).unwrap();
        let result = database.write(|transaction| {
            transaction.execute("INSERT INTO items VALUES (1, 'x')", [])?;
            Err::<(), _>("failed".into())
        });
        assert_eq!(result.unwrap_err().to_string(), "failed");
        assert_eq!(get(&database, 1), None);
        insert(&database, 1, VALUE);
    }

    #[test]
    fn can_only_be_opened_once() {
        let directory = TempDir::new().unwrap();
        let path = database_path(&directory);
        let database = open(&path).unwrap();
        assert!(error_of(open(&path)).contains("another process"));
        insert(&database, 1, VALUE);
        assert!(error_of(open(&path)).contains("another process"));
        drop(database);
        open(&path).unwrap();
    }

    #[test]
    fn data_2_rejects_an_unencrypted_database() {
        let directory = TempDir::new().unwrap();
        let path = database_path(&directory);
        drop(open(&path).unwrap());
        fs::remove_file(&path).unwrap();
        let unencrypted = Connection::open(&path).unwrap();
        unencrypted.execute_batch(TABLES).unwrap();
        drop(unencrypted);
        let before = files(&directory);
        assert!(error_of(open(&path)).contains("damaged"));
        assert!(files(&directory) == before);
    }

    #[test]
    fn creating_can_be_interrupted() {
        let directory = TempDir::new().unwrap();
        let path = database_path(&directory);
        drop(open(&path).unwrap());
        // Only the key was created.
        fs::remove_file(&path).unwrap();
        let (key_path, new_key_path) = (path.with_extension("key"), path.with_extension("new-key"));
        fs::rename(&key_path, &new_key_path).unwrap();
        assert!(!EncryptedDatabase::exists(&path).unwrap());
        assert!(error_of(open_with(&path, &key("fedcba9876543210"))).contains("different secret"));
        insert(&open(&path).unwrap(), 1, VALUE);
        assert_eq!(names(&directory), ["test.db", "test.key"]);

        // The database was created too.
        fs::rename(&key_path, &new_key_path).unwrap();
        assert_eq!(get(&open(&path).unwrap(), 1).as_deref(), Some(VALUE));
        assert_eq!(names(&directory), ["test.db", "test.key"]);
    }

    #[test]
    fn does_not_replace_a_lost_database() {
        let directory = TempDir::new().unwrap();
        let path = database_path(&directory);
        insert(&open(&path).unwrap(), 1, VALUE);
        let content = fs::read(&path).unwrap();
        fs::remove_file(&path).unwrap();
        for _ in 0..2 {
            assert!(EncryptedDatabase::exists(&path).unwrap());
            assert!(error_of(open(&path)).contains("the database is missing"));
            assert_eq!(names(&directory), ["test.key"]);
        }
        fs::write(&path, content).unwrap();
        assert_eq!(get(&open(&path).unwrap(), 1).as_deref(), Some(VALUE));
    }

    #[test]
    fn rejects_other_versions() {
        let directory = TempDir::new().unwrap();
        let path = database_path(&directory);
        insert(&open(&path).unwrap(), 1, VALUE);
        let content = fs::read(&path).unwrap();
        for (version, expected) in [(1, "newer version"), (3, "incompatible version")] {
            let schema = Schema { version, ..SCHEMA };
            let other = EncryptedDatabase::open(&path, &[test_key()], &schema);
            assert!(error_of(other).contains(expected));
            assert!(fs::read(&path).unwrap() == content, "it was changed");
        }
        let database = open(&path).unwrap();
        assert_eq!(get(&database, 1).as_deref(), Some(VALUE));

        // Like all databases that were created before there were versions.
        database
            .write(|t| Ok(t.pragma_update(None, VERSION, 0)?))
            .unwrap();
        drop(database);
        assert!(error_of(open(&path)).contains("incompatible version"));
    }

    #[test]
    fn rejects_other_tables() {
        let directory = TempDir::new().unwrap();
        let path = database_path(&directory);
        insert(&open(&path).unwrap(), 1, VALUE);
        let more = format!("{TABLES} CREATE TABLE more (id INTEGER PRIMARY KEY) STRICT;");
        for tables in ["", &TABLES.replace("value", "content"), &more] {
            let schema = Schema { tables, ..SCHEMA };
            let other = EncryptedDatabase::open(&path, &[test_key()], &schema);
            assert!(error_of(other).contains("incompatible version"));
        }
        assert_eq!(get(&open(&path).unwrap(), 1).as_deref(), Some(VALUE));
    }

    #[test]
    fn does_not_replace_missing_files() {
        let directory = TempDir::new().unwrap();
        let path = database_path(&directory);
        insert(&open(&path).unwrap(), 1, VALUE);
        let key = fs::read(directory.path().join("test.key")).unwrap();
        for damaged in [None, Some(&b""[..]), Some(&key[1..])] {
            fs::remove_file(directory.path().join("test.key")).unwrap();
            if let Some(damaged) = damaged {
                fs::write(directory.path().join("test.key"), damaged).unwrap();
            }
            let before = files(&directory);
            assert!(error_of(open(&path)).contains("key file"));
            assert!(files(&directory) == before);
            fs::write(directory.path().join("test.key"), &key).unwrap();
        }
        assert_eq!(get(&open(&path).unwrap(), 1).as_deref(), Some(VALUE));

        fs::remove_file(&path).unwrap();
        fs::write(directory.path().join("test.db-wal"), "x").unwrap();
        assert!(error_of(open(&path)).contains("missing"));
        EncryptedDatabase::remove(&path).unwrap();
        assert!(names(&directory).is_empty());
    }

    #[test]
    fn does_not_mistake_a_damaged_database_for_an_empty_one() {
        let directory = TempDir::new().unwrap();
        let path = database_path(&directory);
        insert(&open(&path).unwrap(), 1, VALUE);
        let original = fs::read(&path).unwrap();
        let mut damaged: Vec<_> = [0, 1, 100, PAGE - 1]
            .map(|length| original[..length].to_vec())
            .into();
        damaged.extend([1, 100, PAGE, original.len()].map(|length| vec![0; length]));
        damaged.push(b"something else".to_vec());
        for content in damaged {
            fs::write(&path, &content).unwrap();
            assert!(open(&path).is_err(), "length {}", content.len());
            assert!(fs::read(&path).unwrap() == content);
        }
    }

    #[test]
    fn detects_changed_moved_and_missing_pages() {
        let directory = TempDir::new().unwrap();
        let path = database_path(&directory);
        let value = VALUE.repeat(1000);
        insert(&open(&path).unwrap(), 1, &value);
        let original = fs::read(&path).unwrap();
        let pages = original.len() / PAGE;
        assert!(pages > value.len() / PAGE);
        for page in 0..pages {
            let range = page * PAGE..(page + 1) * PAGE;
            let mut changed = original.clone();
            changed[range.start + 100] ^= 1;
            let mut zeroed = original.clone();
            zeroed[range.clone()].fill(0);
            let mut moved = original.clone();
            let other = (page + 1) % pages * PAGE;
            moved.copy_within(other..other + PAGE, range.start);
            let missing = original[..range.start].to_vec();
            for (case, content) in [changed, zeroed, moved, missing].into_iter().enumerate() {
                fs::write(&path, content).unwrap();
                let result = open(&path).and_then(|database| try_get(&database, 1));
                assert!(result.is_err(), "page {page}, case {case}");
                // Nothing is changed based on wrong content.
                if let Ok(database) = open(&path) {
                    let copy = "INSERT INTO items SELECT 2, value FROM items WHERE id = 1";
                    let result = database.write(|transaction| Ok(transaction.execute(copy, [])?));
                    assert!(result.is_err(), "page {page}, case {case}");
                }
            }
        }
    }

    /// The end of the log is what could be incomplete after a power loss, because everything before
    /// is on disk once a change is confirmed.
    #[test]
    fn survives_power_loss() {
        const ENTRIES: i64 = 12;
        let directory = TempDir::new().unwrap();
        let path = database_path(&directory);
        let log = log_path(&path);
        let database = open(&path).unwrap();
        let mut lengths = Vec::new();
        for id in 0..ENTRIES {
            insert(&database, id, &VALUE.repeat(200));
            lengths.push(fs::metadata(&log).unwrap().len() as usize);
        }
        let key = fs::read(key_file::path_of(&path)).unwrap();
        let (content, log) = (fs::read(&path).unwrap(), fs::read(&log).unwrap());
        drop(database);

        let restored = TempDir::new().unwrap();
        let path = database_path(&restored);
        for (confirmed, length) in lengths.iter().enumerate() {
            let end = lengths.get(confirmed + 1).unwrap_or(length);
            for case in 0..6 {
                let mut log = log[..*end].to_vec();
                match case {
                    0 => log.truncate(*length),
                    1 => log.truncate((length + end) / 2 + 7),
                    // Some sectors did not reach the disk.
                    _ => {
                        for sector in log[*length..].chunks_mut(512) {
                            if fastrand::bool() {
                                sector.fill(0);
                            }
                        }
                    }
                }
                fs::write(&path, &content).unwrap();
                fs::write(key_file::path_of(&path), &key).unwrap();
                fs::write(log_path(&path), log).unwrap();
                let database = open(&path).unwrap();
                for id in 0..=confirmed as i64 {
                    assert!(get(&database, id).is_some(), "{confirmed}/{case} lost {id}");
                }
                let count: i64 = database
                    .read(|c| Ok(c.query_row("SELECT count(*) FROM items", [], |row| row.get(0))?))
                    .unwrap();
                assert!((confirmed + 1..=confirmed + 2).contains(&(count as usize)));
            }
        }
    }

    const KILLED_DATABASE: &str = "BLCKS_TEST_KILLED_DATABASE";

    #[test]
    fn keeps_confirmed_changes_when_killed() {
        let directory = TempDir::new().unwrap();
        let path = database_path(&directory);
        let mut confirmed = Vec::new();
        for round in 0..5 {
            let mut process = Command::new(std::env::current_exe().unwrap())
                .args(["--ignored", "--exact", "--nocapture"])
                .arg("tests::writes_until_it_is_killed")
                .env(KILLED_DATABASE, &path)
                .stdout(Stdio::piped())
                .spawn()
                .unwrap();
            let mut lines = BufReader::new(process.stdout.take().unwrap()).lines();
            let mut id = || -> Option<i64> {
                lines.find_map(|line| line.unwrap().strip_prefix("confirmed ")?.parse().ok())
            };
            for _ in 0..20 + 70 * round {
                confirmed.push(id().expect("it ended"));
            }
            process.kill().unwrap();
            process.wait().unwrap();
            confirmed.extend(std::iter::from_fn(id));

            let database = open(&path).unwrap();
            for id in &confirmed {
                assert!(get(&database, *id).is_some(), "lost {id}");
            }
        }
    }

    #[test]
    #[ignore = "started by keeps_confirmed_changes_when_killed"]
    fn writes_until_it_is_killed() {
        let Some(path) = std::env::var_os(KILLED_DATABASE) else {
            return;
        };
        let database = open(Path::new(&path)).unwrap();
        let next = "SELECT coalesce(max(id), 0) + 1 FROM items";
        let first: i64 = database
            .read(|c| Ok(c.query_row(next, [], |row| row.get(0))?))
            .unwrap();
        for id in first..i64::MAX {
            // Long enough that the log is moved to the database now and then.
            insert(&database, id, &VALUE.repeat(300));
            println!("confirmed {id}");
        }
    }
}
