//! Creates and changes the tables of a database in numbered steps. Refinery finds out which of them are
//! missing, and stores in the database which ones were applied.

use std::error::Error;

use blcks_module::BoxError;
use refinery_core::error::Kind;
use refinery_core::traits::sync::{Query, Transaction as Execute};
use refinery_core::{Migrate, Migration as Step, Runner};
use rusqlite::types::Type;
use rusqlite::{Row, Transaction};
use time::OffsetDateTime;
use time::format_description::well_known::Rfc3339;

/// Must never change once it was released, not even a comment, because it is not applied again.
#[derive(Clone, Copy)]
pub struct Migration<'a> {
    /// `V<number>__<description>`
    pub name: &'a str,
    pub sql: &'a str,
}

/// Includes a file from the directory `migrations` of the crate, by its name without `.sql`.
#[macro_export]
macro_rules! migration {
    ($name:literal) => {
        $crate::Migration {
            name: $name,
            sql: include_str!(concat!(
                env!("CARGO_MANIFEST_DIR"),
                "/migrations/",
                $name,
                ".sql"
            )),
        }
    };
}

/// Applies the missing migrations to an existing database. In case of an error, the transaction must
/// not be committed.
pub(crate) fn update(transaction: &Transaction, migrations: &[Migration]) -> Result<(), BoxError> {
    // Refinery would treat it as a new database.
    if !transaction.table_exists(None, HISTORY)? {
        return Err(incompatible());
    }
    apply(transaction, migrations)
}

/// Applies the missing migrations, which are all of them if the database is new.
pub(crate) fn apply(transaction: &Transaction, migrations: &[Migration]) -> Result<(), BoxError> {
    let steps = migrations.iter().map(|m| Step::unapplied(m.name, m.sql));
    let steps: Vec<_> = steps.collect::<Result<_, _>>()?;
    let mut runner = Runner::new(&steps).set_grouped(true);
    runner.set_migration_table_name(HISTORY);
    let Err(error) = runner.run(&mut Connected(transaction)) else {
        return Ok(());
    };
    Err(match error.kind() {
        Kind::MissingVersion(step) if steps.iter().all(|s| s.version() != step.version()) => {
            "the database was created by a newer version of blcks".into()
        }
        Kind::MissingVersion(_) | Kind::DivergentVersion(..) => incompatible(),
        _ => format!("could not update the tables of the database: {error}").into(),
    })
}

/// The table of refinery.
const HISTORY: &str = "refinery_schema_history";

fn incompatible() -> BoxError {
    "the database was created by an incompatible version".into()
}

/// Connects refinery with SQLite. Its own driver does not support the current version of rusqlite, and
/// uses several transactions.
struct Connected<'a>(&'a Transaction<'a>);

impl Execute for Connected<'_> {
    type Error = rusqlite::Error;

    fn execute<'a, T: Iterator<Item = &'a str>>(&mut self, queries: T) -> rusqlite::Result<usize> {
        let mut count = 0;
        for query in queries {
            self.0.execute_batch(query)?;
            count += 1;
        }
        Ok(count)
    }
}

impl Query<Vec<Step>> for Connected<'_> {
    fn query(&mut self, query: &str) -> rusqlite::Result<Vec<Step>> {
        let mut select = self.0.prepare(query)?;
        select.query_map([], applied)?.collect()
    }
}

impl Migrate for Connected<'_> {}

fn applied(row: &Row) -> rusqlite::Result<Step> {
    fn invalid(column: usize, error: impl Error + Send + Sync + 'static) -> rusqlite::Error {
        rusqlite::Error::FromSqlConversionFailure(column, Type::Text, Box::new(error))
    }
    let (applied_on, checksum): (String, String) = (row.get(2)?, row.get(3)?);
    Ok(Step::applied(
        row.get(0)?,
        row.get(1)?,
        OffsetDateTime::parse(&applied_on, &Rfc3339).map_err(|error| invalid(2, error))?,
        checksum.parse().map_err(|error| invalid(3, error))?,
    ))
}
