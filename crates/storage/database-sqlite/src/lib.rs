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
mod migrations;

use std::ffi::OsString;
use std::fs;
use std::io;
use std::path::{Path, PathBuf};
use std::sync::{Mutex, MutexGuard, PoisonError};

use blcks_core::storage::private_files::{
    create_file, create_parent, remove_file, remove_temporary,
};
use blcks_encryption::Key;
use blcks_encryption::envelope::StorageKey;
use blcks_module::BoxError;
use rusqlite::{Connection, Transaction, TransactionBehavior};

use self::connection::{check_pages, connect, damaged, describe, describe_any, open_file, prepare};
pub use self::migrations::Migration;

/// The size of the smallest database.
const PAGE: u64 = 4096;

/// Its files are locked until it is dropped.
pub struct EncryptedDatabase {
    path: PathBuf,
    /// There is only one, because it is the only one that can use the files.
    connection: Mutex<Connection>,
}

impl EncryptedDatabase {
    /// Opens the database and applies the missing migrations, or creates it with the first key and all
    /// migrations. Creates its directory if it is missing. Fails if another process uses it, if it
    /// contains unknown or changed migrations, or if only its key is left.
    pub fn open(
        path: &Path,
        keys: &[StorageKey],
        migrations: &[Migration],
    ) -> Result<Self, BoxError> {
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
            create(path, keys, migrations)?
        };
        let connection = connect(path, &data_key).map_err(describe)?;
        let database = Self {
            path: path.to_path_buf(),
            connection: Mutex::new(connection),
        };
        // Locks the files, and fails now if the content can not be decrypted.
        database.write(|transaction| migrations::update(transaction, migrations))?;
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
fn create(path: &Path, keys: &[StorageKey], migrations: &[Migration]) -> Result<Key, BoxError> {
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
        let mut connection = open_file(temporary, &data_key)?;
        // The file is not used if this is interrupted, so no other files are needed.
        connection.execute_batch(
            "PRAGMA journal_mode = OFF; PRAGMA synchronous = OFF; PRAGMA auto_vacuum = NONE;",
        )?;
        let transaction = connection.transaction()?;
        migrations::apply(&transaction, migrations)?;
        transaction.commit()?;
        connection.close().map_err(|(_, error)| error)?;
        Ok(())
    })?;
    key_file::finish_creation(path)?;
    Ok(data_key)
}

#[cfg(test)]
mod tests;
