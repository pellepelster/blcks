//! How the key-value pairs are stored and changed on each node.

use std::collections::BTreeMap;

use blcks_module::BoxError;
use blcks_raft::{Payload, ReplicatedState};
use rusqlite::{Connection, OptionalExtension, Transaction};
use serde::{Deserialize, Serialize};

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
        "CREATE TABLE key_value (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL) STRICT;"
    }

    fn apply(&self, transaction: &Transaction, change: &Payload) -> Result<(), BoxError> {
        match change.parse()? {
            Command::Set { key, value } => {
                transaction.prepare_cached(SET)?.execute((key, value))?;
            }
            Command::Delete { key } => {
                transaction
                    .prepare_cached("DELETE FROM key_value WHERE key = ?1")?
                    .execute([key])?;
            }
        }
        Ok(())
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
        let mut set = transaction.prepare_cached(SET)?;
        for pair in pairs {
            set.execute(pair)?;
        }
        Ok(())
    }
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
            KeyValueState.apply(transaction, &change).unwrap();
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
    fn rejects_unknown_changes() {
        let mut database = database();
        let transaction = database.transaction().unwrap();
        let unknown = Payload::new(&"unknown").unwrap();
        assert!(KeyValueState.apply(&transaction, &unknown).is_err());
    }
}
