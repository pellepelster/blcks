//! Connections to encrypted databases, and what their errors mean.

use std::fmt::Write as _;
use std::io::{self, ErrorKind};
use std::path::Path;
use std::sync::Once;
use std::time::Duration;

use blcks_encryption::envelope::invalid_data;
use blcks_encryption::{KEY, Key};
use blcks_module::BoxError;
use rusqlite::{Connection, OpenFlags};
use zeroize::Zeroizing;

pub(crate) fn connect(path: &Path, key: &Key) -> rusqlite::Result<Connection> {
    let connection = open_file(path, key)?;
    // Before the first access, so that no file for sharing the database is created. That one would
    // not be encrypted.
    connection.execute_batch("PRAGMA locking_mode = EXCLUSIVE;")?;
    connection.query_row("PRAGMA journal_mode = WAL", [], |row| {
        match row.get_ref(0)?.as_str()? {
            "wal" => Ok(()),
            _ => Err(rusqlite::Error::InvalidQuery),
        }
    })?;
    // Every transaction is on disk once it is committed.
    connection.execute_batch("PRAGMA synchronous = FULL;")?;
    Ok(connection)
}

/// Does not read anything yet.
pub(crate) fn open_file(path: &Path, key: &Key) -> rusqlite::Result<Connection> {
    // SQLite can already be used by other threads while SQLCipher is still being initialized, and then
    // it rejects every key. So the first connection has to be complete before all others.
    static INITIALIZED: Once = Once::new();
    INITIALIZED.call_once(|| drop(Connection::open_in_memory()));

    // Neither creates a missing file, nor treats the path as a URI.
    let flags = OpenFlags::SQLITE_OPEN_READ_WRITE | OpenFlags::SQLITE_OPEN_NO_MUTEX;
    let connection = Connection::open_with_flags(path, flags)?;
    connection.busy_timeout(Duration::ZERO)?;
    // Errors are returned, and do not have to be printed too. Memory is erased when it is freed.
    connection
        .execute_batch("PRAGMA cipher_log_level = NONE; PRAGMA cipher_memory_security = ON;")?;

    // Has the length of a key, so SQLCipher does not derive one from it.
    let mut statement = Zeroizing::new(String::with_capacity(2 * KEY + 32));
    statement.push_str("PRAGMA key = \"x'");
    for byte in key.as_bytes() {
        let _ = write!(statement, "{byte:02x}");
    }
    statement.push_str("'\";");
    connection.execute_batch(&statement)?;

    // Temporary files would not be encrypted (DATA-1, DATA-2).
    connection.execute_batch("PRAGMA temp_store = MEMORY;")?;
    Ok(connection)
}

/// Has to be called before everything that uses the connection. Undoes what the last use has not
/// finished.
pub(crate) fn prepare(connection: &Connection, read_only: bool) -> rusqlite::Result<()> {
    if !connection.is_autocommit() {
        connection.execute_batch("ROLLBACK")?;
    }
    connection.pragma_update(None, "query_only", read_only)
}

/// Has to be called after everything that reads. If a page is damaged, SQLCipher returns zeros instead
/// of its content, and an error only when the next page is read. Fails from then on.
pub(crate) fn check_pages(connection: &Connection) -> Result<(), BoxError> {
    // The result is part of the prepared statement, so it must not be cached.
    let is_valid = connection
        .query_row("PRAGMA cipher_status", [], |row| {
            Ok(row.get_ref(0)?.as_str()? == "1")
        })
        .map_err(describe)?;
    if is_valid { Ok(()) } else { Err(damaged()) }
}

pub(crate) fn damaged() -> BoxError {
    invalid_data("the database is damaged, or was modified").into()
}

pub(crate) fn describe_any(error: BoxError) -> BoxError {
    match error.downcast::<rusqlite::Error>() {
        Ok(error) => describe(*error),
        Err(error) => error,
    }
}

pub(crate) fn describe(error: rusqlite::Error) -> BoxError {
    use rusqlite::ErrorCode::{DatabaseBusy, DatabaseCorrupt, DatabaseLocked, NotADatabase};
    match error.sqlite_error_code() {
        Some(DatabaseBusy | DatabaseLocked) => {
            io::Error::new(ErrorKind::WouldBlock, "it is used by another process").into()
        }
        Some(DatabaseCorrupt | NotADatabase) => damaged(),
        _ => error.into(),
    }
}
