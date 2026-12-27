//! How the key-value pairs are stored and changed on each node.

use std::collections::BTreeMap;

use blcks_module::BoxError;
use blcks_raft::{Outcome, Payload, ReplicatedState};
use rusqlite::{Connection, OptionalExtension, Transaction};
use serde::{Deserialize, Serialize};

/// Of all keys and values together, in bytes of UTF-8.
pub const MAX_SIZE: i64 = 32 * 1024 * 1024;

// A snapshot is a single value of the database, which can not be larger than 1 GB. Raft stops if it can
// not be stored. As JSON, each byte can need up to six, and there are some more for each pair.
const _: () = assert!(MAX_SIZE * 12 < 1_000_000_000);

const SET: &str = "INSERT OR REPLACE INTO key_value (key, value) VALUES (?1, ?2)";

#[derive(Serialize, Deserialize)]
pub enum Command {
    Set { key: String, value: String },
    Delete { key: String },
}

/// A snapshot consists of all pairs.
type Pairs = BTreeMap<String, String>;

pub struct KeyValueState;

impl ReplicatedState for KeyValueState {
    fn schema(&self) -> &'static str {
        "
        CREATE TABLE key_value (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL) STRICT;
        -- A single row, so that not all pairs have to be read for each change.
        CREATE TABLE key_value_size (bytes INTEGER NOT NULL) STRICT;
        INSERT INTO key_value_size (bytes) VALUES (0);
        "
    }

    fn apply(&self, transaction: &Transaction, change: &Payload) -> Result<Outcome, BoxError> {
        apply(transaction, change.parse()?, MAX_SIZE)
    }

    fn snapshot(&self, transaction: &Transaction) -> Result<Payload, BoxError> {
        let mut select = transaction.prepare_cached("SELECT key, value FROM key_value")?;
        let rows = select.query_map([], |row| Ok((row.get(0)?, row.get(1)?)))?;
        let pairs: Pairs = rows.collect::<Result<_, _>>()?;
        Payload::new(&pairs)
    }

    fn restore(&self, transaction: &Transaction, snapshot: &Payload) -> Result<(), BoxError> {
        let pairs: Pairs = snapshot.parse()?;
        transaction.execute("DELETE FROM key_value", [])?;
        set_total_size(
            transaction,
            pairs.iter().map(|(key, value)| size(key, value)).sum(),
        )?;
        let mut set = transaction.prepare_cached(SET)?;
        for pair in pairs {
            set.execute(pair)?;
        }
        Ok(())
    }
}

fn apply(transaction: &Transaction, command: Command, max_size: i64) -> Result<Outcome, BoxError> {
    match command {
        Command::Set { key, value } => {
            let others = total_size(transaction)? - size_of(transaction, &key)?;
            let size = others + size(&key, &value);
            if size > max_size {
                return Ok(Outcome::Full {
                    limit: max_size.unsigned_abs(),
                });
            }
            set_total_size(transaction, size)?;
            transaction.prepare_cached(SET)?.execute((key, value))?;
        }
        Command::Delete { key } => {
            let size = total_size(transaction)? - size_of(transaction, &key)?;
            set_total_size(transaction, size)?;
            transaction
                .prepare_cached("DELETE FROM key_value WHERE key = ?1")?
                .execute([key])?;
        }
    }
    Ok(Outcome::Applied)
}

fn size(key: &str, value: &str) -> i64 {
    (key.len() + value.len()) as i64
}

/// Of a stored pair, 0 if there is none.
fn size_of(connection: &Connection, key: &str) -> Result<i64, BoxError> {
    let mut select = connection.prepare_cached(
        "SELECT octet_length(key) + octet_length(value) FROM key_value WHERE key = ?1",
    )?;
    let size = select.query_row([key], |row| row.get(0)).optional()?;
    Ok(size.unwrap_or(0))
}

fn total_size(connection: &Connection) -> Result<i64, BoxError> {
    let mut select = connection.prepare_cached("SELECT bytes FROM key_value_size")?;
    Ok(select.query_row([], |row| row.get(0))?)
}

fn set_total_size(transaction: &Transaction, size: i64) -> Result<(), BoxError> {
    transaction
        .prepare_cached("UPDATE key_value_size SET bytes = ?1")?
        .execute([size])?;
    Ok(())
}

pub fn get(connection: &Connection, key: &str) -> Result<Option<String>, BoxError> {
    let mut select = connection.prepare_cached("SELECT value FROM key_value WHERE key = ?1")?;
    Ok(select.query_row([key], |row| row.get(0)).optional()?)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn database() -> Connection {
        let connection = Connection::open_in_memory().unwrap();
        connection.execute_batch(KeyValueState.schema()).unwrap();
        connection
    }

    fn apply(transaction: &Transaction, command: &Command) {
        let change = Payload::new(command).unwrap();
        // The second time has no further effect.
        for _ in 0..2 {
            let outcome = KeyValueState.apply(transaction, &change).unwrap();
            assert_eq!(outcome, Outcome::Applied);
        }
    }

    fn set(transaction: &Transaction, key: &str, value: &str) {
        let (key, value) = (key.to_string(), value.to_string());
        apply(transaction, &Command::Set { key, value });
    }

    #[test]
    fn sets_and_deletes_values() {
        let mut database = database();
        let transaction = database.transaction().unwrap();
        assert_eq!(get(&transaction, "a").unwrap(), None);
        set(&transaction, "a", "1");
        set(&transaction, "b", "2");
        set(&transaction, "a", "3");
        assert_eq!(get(&transaction, "a").unwrap().unwrap(), "3");
        let key = "a".to_string();
        apply(&transaction, &Command::Delete { key });
        assert_eq!(get(&transaction, "a").unwrap(), None);
        assert_eq!(get(&transaction, "b").unwrap().unwrap(), "2");
    }

    #[test]
    fn a_snapshot_replaces_everything() {
        let (mut from, mut to) = (database(), database());
        let from = from.transaction().unwrap();
        set(&from, "a", "1");
        set(&from, "ä \"\n", "");
        let snapshot = KeyValueState.snapshot(&from).unwrap();

        let to = to.transaction().unwrap();
        set(&to, "a", "2");
        set(&to, "b", "2");
        KeyValueState.restore(&to, &snapshot).unwrap();
        assert_eq!(get(&to, "a").unwrap().unwrap(), "1");
        assert_eq!(get(&to, "ä \"\n").unwrap().unwrap(), "");
        assert_eq!(get(&to, "b").unwrap(), None);
    }

    #[test]
    fn counts_the_size_of_all_pairs() {
        let mut database = database();
        let transaction = database.transaction().unwrap();
        let counted =
            "SELECT coalesce(sum(octet_length(key) + octet_length(value)), 0) FROM key_value";
        let check = |expected: i64| {
            let counted: i64 = transaction
                .query_row(counted, [], |row| row.get(0))
                .unwrap();
            assert_eq!(
                (total_size(&transaction).unwrap(), counted),
                (expected, expected)
            );
        };
        check(0);
        set(&transaction, "a", "123");
        check(4);
        // Bytes are counted, not characters, also after a zero.
        set(&transaction, "ä", "ö\0ü");
        check(11);
        set(&transaction, "a", "1");
        check(9);
        let snapshot = KeyValueState.snapshot(&transaction).unwrap();
        for key in ["ä", "missing"] {
            let key = key.to_string();
            apply(&transaction, &Command::Delete { key });
            check(2);
        }
        KeyValueState.restore(&transaction, &snapshot).unwrap();
        check(9);
    }

    #[test]
    fn rejects_only_what_exceeds_the_limit() {
        let mut database = database();
        let transaction = database.transaction().unwrap();
        let set = |key: &str, value: &str| {
            let (key, value) = (key.to_string(), value.to_string());
            super::apply(&transaction, Command::Set { key, value }, 10).unwrap()
        };
        let full = Outcome::Full { limit: 10 };
        assert_eq!(set("a", "1234"), Outcome::Applied);
        assert_eq!(set("b", "12345"), full);
        assert_eq!(set("b", "1234"), Outcome::Applied);
        assert_eq!(set("c", ""), full);
        assert_eq!(set("a", "12345"), full);
        assert_eq!(total_size(&transaction).unwrap(), 10);
        assert_eq!(get(&transaction, "a").unwrap().unwrap(), "1234");
        assert_eq!(get(&transaction, "c").unwrap(), None);

        // Replacing a value with one of the same size, and making space, is still possible.
        assert_eq!(set("a", "4321"), Outcome::Applied);
        assert_eq!(set("a", ""), Outcome::Applied);
        assert_eq!(set("c", "123"), Outcome::Applied);
        let key = "b".to_string();
        apply(&transaction, &Command::Delete { key });
        assert_eq!(set("c", "123456"), Outcome::Applied);
    }

    #[test]
    fn the_limit_applies_to_replicated_changes() {
        let mut database = database();
        let transaction = database.transaction().unwrap();
        let value = "x".repeat(MAX_SIZE as usize);
        let key = "a".to_string();
        let change = Payload::new(&Command::Set { key, value }).unwrap();
        let outcome = KeyValueState.apply(&transaction, &change).unwrap();
        let limit = MAX_SIZE.unsigned_abs();
        assert_eq!(outcome, Outcome::Full { limit });
    }

    #[test]
    fn rejects_unknown_changes() {
        let mut database = database();
        let transaction = database.transaction().unwrap();
        let unknown = Payload::new(&"unknown").unwrap();
        assert!(KeyValueState.apply(&transaction, &unknown).is_err());
    }
}
