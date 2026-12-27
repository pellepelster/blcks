//! Simple replicated data for tests.

use std::collections::BTreeMap;
use std::io;

use blcks_module::BoxError;
use rusqlite::{OptionalExtension, Transaction};

use crate::{Node, Outcome, Payload, ReplicatedState};

/// There is never space for this value.
pub const TOO_LARGE: &str = "too large";

pub struct TestState;

/// Sets the value of a key.
pub fn change(key: &str, value: &str) -> Payload {
    Payload::new(&(key, value)).unwrap()
}

pub async fn get(node: &Node, key: &'static str) -> io::Result<Option<String>> {
    node.read(move |connection| {
        let mut select = connection.prepare("SELECT value FROM test WHERE key = ?1")?;
        Ok(select.query_row([key], |row| row.get(0)).optional()?)
    })
    .await
}

fn set(transaction: &Transaction, key: &str, value: &str) -> Result<(), BoxError> {
    transaction.execute(
        "INSERT OR REPLACE INTO test (key, value) VALUES (?1, ?2)",
        (key, value),
    )?;
    Ok(())
}

impl ReplicatedState for TestState {
    fn schema(&self) -> &'static str {
        "CREATE TABLE test (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL) STRICT;"
    }

    fn apply(&self, transaction: &Transaction, change: &Payload) -> Result<Outcome, BoxError> {
        let (key, value): (String, String) = change.parse()?;
        if value == TOO_LARGE {
            return Ok(Outcome::Full { limit: 1 });
        }
        set(transaction, &key, &value)?;
        Ok(Outcome::Applied)
    }

    fn snapshot(&self, transaction: &Transaction) -> Result<Payload, BoxError> {
        let mut select = transaction.prepare("SELECT key, value FROM test")?;
        let rows = select.query_map([], |row| Ok((row.get(0)?, row.get(1)?)))?;
        let data: BTreeMap<String, String> = rows.collect::<Result<_, _>>()?;
        Payload::new(&data)
    }

    fn restore(&self, transaction: &Transaction, snapshot: &Payload) -> Result<(), BoxError> {
        transaction.execute("DELETE FROM test", [])?;
        let data: BTreeMap<String, String> = snapshot.parse()?;
        for (key, value) in &data {
            set(transaction, key, value)?;
        }
        Ok(())
    }
}
