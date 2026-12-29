//! How the key-value pairs are stored and changed on each node.

use std::collections::BTreeMap;

use blcks_module::BoxError;
use rusqlite::{Connection, OptionalExtension, Transaction};
use serde::{Deserialize, Serialize};

use crate::key_value::Payload;

const SET: &str = "INSERT OR REPLACE INTO key_value (key, value) VALUES (?1, ?2)";

#[derive(Serialize, Deserialize)]
pub(crate) enum Command {
    Set {
        key: String,
        value: String,
    },
    Delete {
        key: String,
    },
    /// Sets the value only if it is still the expected one, `None` if there was no such key.
    Replace {
        key: String,
        expected: Option<String>,
        value: String,
    },
}

/// The only one that this node can read, and the one that it writes.
const SNAPSHOT_VERSION: u32 = 1;

/// The only part of a snapshot that must never change.
#[derive(Deserialize)]
struct AnySnapshot {
    version: u32,
}

#[derive(Serialize, Deserialize)]
struct Snapshot {
    version: u32,
    pairs: BTreeMap<String, String>,
}

/// Fails if this node does not know the change. Never tells its content.
pub(crate) fn check(change: &Payload) -> Result<(), BoxError> {
    let command: Result<Command, _> = change.parse();
    command.map(|_| ()).map_err(|_| "unknown change".into())
}

/// Returns whether the change was made. Applying the same change twice has no further effect. Raft can
/// not continue after an error.
pub(crate) fn apply(transaction: &Transaction, change: &Payload) -> Result<bool, BoxError> {
    match change.parse()? {
        Command::Set { key, value } => {
            transaction.prepare_cached(SET)?.execute((key, value))?;
        }
        Command::Delete { key } => {
            transaction
                .prepare_cached("DELETE FROM key_value WHERE key = ?1")?
                .execute([key])?;
        }
        Command::Replace {
            key,
            expected,
            value,
        } => {
            if get(transaction, &key)? != expected {
                return Ok(false);
            }
            transaction.prepare_cached(SET)?.execute((key, value))?;
        }
    }
    Ok(true)
}

/// All pairs, in the form that `restore` needs.
pub(crate) fn snapshot(transaction: &Transaction) -> Result<Payload, BoxError> {
    let mut select = transaction.prepare_cached("SELECT key, value FROM key_value")?;
    let rows = select.query_map([], |row| Ok((row.get(0)?, row.get(1)?)))?;
    Payload::new(&Snapshot {
        version: SNAPSHOT_VERSION,
        pairs: rows.collect::<Result<_, _>>()?,
    })
}

/// Replaces all pairs.
pub(crate) fn restore(transaction: &Transaction, snapshot: &Payload) -> Result<(), BoxError> {
    let AnySnapshot { version } = snapshot.parse()?;
    if version != SNAPSHOT_VERSION {
        return Err(format!("the snapshot has the unknown version {version}").into());
    }
    let Snapshot { pairs, .. } = snapshot.parse()?;
    transaction.execute("DELETE FROM key_value", [])?;
    let mut set = transaction.prepare_cached(SET)?;
    for pair in pairs {
        set.execute(pair)?;
    }
    Ok(())
}

pub(crate) fn get(connection: &Connection, key: &str) -> Result<Option<String>, BoxError> {
    let mut select = connection.prepare_cached("SELECT value FROM key_value WHERE key = ?1")?;
    Ok(select.query_row([key], |row| row.get(0)).optional()?)
}

/// All pairs whose key starts with the prefix, sorted by the key.
pub(crate) fn list(
    connection: &Connection,
    prefix: &str,
) -> Result<Vec<(String, String)>, BoxError> {
    let mut select = connection
        .prepare_cached("SELECT key, value FROM key_value WHERE key >= ?1 ORDER BY key")?;
    let rows = select.query_map([prefix], |row| Ok((row.get(0)?, row.get(1)?)))?;
    // They come in the order of their bytes, so none is left after the first one that does not match.
    let is_below = |row: &rusqlite::Result<(String, String)>| match row {
        Ok((key, _)) => key.starts_with(prefix),
        Err(_) => true,
    };
    Ok(rows.take_while(is_below).collect::<Result<_, _>>()?)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::storage::MIGRATIONS;

    fn database() -> Connection {
        let connection = Connection::open_in_memory().unwrap();
        for migration in MIGRATIONS {
            connection.execute_batch(migration.sql).unwrap();
        }
        connection
    }

    fn apply(transaction: &Transaction, command: &Command) {
        let change = Payload::new(command).unwrap();
        // The second time has no further effect.
        for _ in 0..2 {
            super::apply(transaction, &change).unwrap();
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
    fn replaces_only_the_expected_value() {
        let mut database = database();
        let transaction = database.transaction().unwrap();
        let replace = |expected: Option<&str>, value: &str| {
            let change = Payload::new(&Command::Replace {
                key: "a".to_string(),
                expected: expected.map(str::to_string),
                value: value.to_string(),
            });
            let replaced = super::apply(&transaction, &change.unwrap()).unwrap();
            (replaced, get(&transaction, "a").unwrap())
        };
        let value = |value: &str| Some(value.to_string());
        assert_eq!(replace(Some("1"), "2"), (false, None));
        assert_eq!(replace(None, "1"), (true, value("1")));
        assert_eq!(replace(None, "2"), (false, value("1")));
        assert_eq!(replace(Some(""), "2"), (false, value("1")));
        assert_eq!(replace(Some("1"), "2"), (true, value("2")));
    }

    #[test]
    fn a_snapshot_replaces_everything() {
        let (mut from, mut to) = (database(), database());
        let from = from.transaction().unwrap();
        set(&from, "a", "1");
        set(&from, "ä \"\n", "");
        let snapshot = super::snapshot(&from).unwrap();

        let to = to.transaction().unwrap();
        set(&to, "a", "2");
        set(&to, "b", "2");
        super::restore(&to, &snapshot).unwrap();
        assert_eq!(get(&to, "a").unwrap().unwrap(), "1");
        assert_eq!(get(&to, "ä \"\n").unwrap().unwrap(), "");
        assert_eq!(get(&to, "b").unwrap(), None);
    }

    #[test]
    fn rejects_unknown_snapshots() {
        let mut database = database();
        let transaction = database.transaction().unwrap();
        set(&transaction, "a", "1");
        let snapshot = |text: &str| serde_json::from_str::<Payload>(text).unwrap();
        // Everything else can be different in another version.
        let newer = snapshot(r#"{"version":2,"other":1}"#);
        let error = super::restore(&transaction, &newer).unwrap_err();
        assert!(error.to_string().contains("unknown version 2"), "{error}");
        let without_version = snapshot(r#"{"b":"2"}"#);
        assert!(super::restore(&transaction, &without_version).is_err());
        assert_eq!(get(&transaction, "a").unwrap().unwrap(), "1");
        assert_eq!(get(&transaction, "b").unwrap(), None);
    }

    /// If this fails, the database possibly needs a migration, and the snapshot a new version.
    #[test]
    fn changes_and_snapshots_have_a_fixed_format() {
        let mut database = database();
        let transaction = database.transaction().unwrap();
        for (change, snapshot) in [
            (
                r#"{"Set":{"key":"a","value":"1"}}"#,
                r#"{"version":1,"pairs":{"a":"1"}}"#,
            ),
            (r#"{"Delete":{"key":"a"}}"#, r#"{"version":1,"pairs":{}}"#),
            (
                r#"{"Replace":{"key":"a","expected":null,"value":"1"}}"#,
                r#"{"version":1,"pairs":{"a":"1"}}"#,
            ),
            (
                r#"{"Replace":{"key":"a","expected":"1","value":"2"}}"#,
                r#"{"version":1,"pairs":{"a":"2"}}"#,
            ),
        ] {
            let payload = serde_json::from_str::<Payload>(change).unwrap();
            let command: Command = payload.parse().unwrap();
            assert_eq!(serde_json::to_string(&command).unwrap(), change);
            super::apply(&transaction, &payload).unwrap();
            let created = super::snapshot(&transaction).unwrap();
            assert_eq!(serde_json::to_string(&created).unwrap(), snapshot);
        }
    }

    #[test]
    fn rejects_unknown_changes() {
        let mut database = database();
        let transaction = database.transaction().unwrap();
        let unknown = Payload::new(&"private").unwrap();
        assert_eq!(check(&unknown).unwrap_err().to_string(), "unknown change");
        assert!(super::apply(&transaction, &unknown).is_err());
    }

    #[test]
    fn lists_only_the_keys_with_the_prefix() {
        let mut connection = database();
        let transaction = connection.transaction().unwrap();
        for key in [
            "a",
            "a/",
            "a/2",
            "a/1",
            "a/ä",
            "a/\u{10ffff}",
            "a-2/1",
            "a0",
            "A/1",
            "b/1",
            "%",
        ] {
            let (key, value) = (key.to_string(), format!("value of {key}"));
            apply(&transaction, &Command::Set { key, value });
        }
        let keys = |prefix| {
            let pairs = list(&transaction, prefix).unwrap().into_iter();
            pairs
                .map(|(key, value)| {
                    assert_eq!(value, format!("value of {key}"));
                    key
                })
                .collect::<Vec<_>>()
        };
        assert_eq!(keys("a/"), ["a/", "a/1", "a/2", "a/ä", "a/\u{10ffff}"]);
        assert_eq!(keys("b/"), ["b/1"]);
        assert!(keys("%/").is_empty() && keys("c").is_empty());
        assert_eq!(keys("").len(), 11);
    }
}
