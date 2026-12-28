//! The Raft log, and the vote of this node.

use std::fmt::Debug;
use std::io;
use std::ops::{Bound, RangeBounds};

use blcks_module::BoxError;
use openraft::alias::{EntryOf, LogIdOf, VoteOf};
use openraft::storage::{IOFlushed, RaftLogStorage};
use openraft::{LogState, OptionalSend, RaftLogReader};

use super::{LAST_PURGED, Storage, VOTE, get_meta, set_meta};
use crate::model::TypeConfig;

/// SQLite only knows signed numbers.
fn row_id(index: u64) -> Result<i64, BoxError> {
    Ok(index.try_into()?)
}

/// The first and last index of a range. No entry has an index that is larger than a row ID can be.
fn limits(range: &impl RangeBounds<u64>) -> (i64, i64) {
    let clamp = |index: i128| index.clamp(-1, i64::MAX.into()) as i64;
    let first = match range.start_bound() {
        Bound::Included(index) => (*index).into(),
        Bound::Excluded(index) => i128::from(*index) + 1,
        Bound::Unbounded => 0,
    };
    let last = match range.end_bound() {
        Bound::Included(index) => (*index).into(),
        Bound::Excluded(index) => i128::from(*index) - 1,
        Bound::Unbounded => i64::MAX.into(),
    };
    (clamp(first), clamp(last))
}

/// Entries that are read, and sent to another node, at once. So slow connections are not blocked for
/// long. A single entry can be larger.
const MAX_ENTRIES_SIZE: usize = 1024 * 1024;

impl Storage {
    /// Ends before the first entry with which all would be larger, but there is at least one.
    async fn read_entries(
        &self,
        range: impl RangeBounds<u64>,
        max_size: usize,
    ) -> io::Result<Vec<EntryOf<TypeConfig>>> {
        let limits = limits(&range);
        self.read(move |connection| {
            let mut select = connection
                .prepare_cached("SELECT entry FROM log WHERE id BETWEEN ?1 AND ?2 ORDER BY id")?;
            let mut rows = select.query(limits)?;
            let (mut entries, mut size) = (Vec::new(), 0);
            while let Some(row) = rows.next()? {
                let entry = row.get_ref(0)?.as_blob()?;
                size += entry.len();
                if size > max_size && !entries.is_empty() {
                    break;
                }
                entries.push(serde_json::from_slice(entry)?);
            }
            Ok(entries)
        })
        .await
    }
}

impl RaftLogReader<TypeConfig> for Storage {
    async fn try_get_log_entries<RB: RangeBounds<u64> + Clone + Debug + OptionalSend>(
        &mut self,
        range: RB,
    ) -> io::Result<Vec<EntryOf<TypeConfig>>> {
        self.read_entries(range, usize::MAX).await
    }

    /// The ones that are sent to another node. The rest is read next.
    async fn limited_get_log_entries(
        &mut self,
        start: u64,
        end: u64,
    ) -> io::Result<Vec<EntryOf<TypeConfig>>> {
        self.read_entries(start..end, MAX_ENTRIES_SIZE).await
    }

    async fn read_vote(&mut self) -> io::Result<Option<VoteOf<TypeConfig>>> {
        self.read_meta(VOTE).await
    }
}

impl RaftLogStorage<TypeConfig> for Storage {
    type LogReader = Self;

    async fn get_log_state(&mut self) -> io::Result<LogState<TypeConfig>> {
        self.read(|connection| {
            let last_purged_log_id = get_meta(connection, LAST_PURGED)?;
            let mut select =
                connection.prepare_cached("SELECT entry FROM log ORDER BY id DESC LIMIT 1")?;
            let last_log_id = match select.query([])?.next()? {
                Some(row) => {
                    let entry: EntryOf<TypeConfig> =
                        serde_json::from_slice(row.get_ref(0)?.as_blob()?)?;
                    Some(entry.log_id)
                }
                None => last_purged_log_id,
            };
            Ok(LogState {
                last_purged_log_id,
                last_log_id,
            })
        })
        .await
    }

    async fn get_log_reader(&mut self) -> Self {
        self.clone()
    }

    async fn save_vote(&mut self, vote: &VoteOf<TypeConfig>) -> io::Result<()> {
        let vote = *vote;
        self.write(move |transaction| set_meta(transaction, VOTE, &vote))
            .await
    }

    async fn append<I>(&mut self, entries: I, callback: IOFlushed<TypeConfig>) -> io::Result<()>
    where
        I: IntoIterator<Item = EntryOf<TypeConfig>> + OptionalSend,
        I::IntoIter: OptionalSend,
    {
        let entries: Vec<_> = entries.into_iter().collect();
        self.write(move |transaction| {
            let mut insert = transaction
                .prepare_cached("INSERT OR REPLACE INTO log (id, entry) VALUES (?1, ?2)")?;
            for entry in entries {
                let id = row_id(entry.log_id.index())?;
                insert.execute((id, serde_json::to_vec(&entry)?))?;
            }
            Ok(())
        })
        .await?;
        callback.io_completed(Ok(()));
        Ok(())
    }

    async fn truncate_after(&mut self, last_log_id: Option<LogIdOf<TypeConfig>>) -> io::Result<()> {
        let first_removed = last_log_id.map_or(0, |id| id.index() + 1);
        self.write(move |transaction| {
            let first_removed = row_id(first_removed)?;
            transaction.execute("DELETE FROM log WHERE id >= ?1", [first_removed])?;
            Ok(())
        })
        .await
    }

    async fn purge(&mut self, log_id: LogIdOf<TypeConfig>) -> io::Result<()> {
        self.write(move |transaction| {
            let last_removed = row_id(log_id.index())?;
            transaction.execute("DELETE FROM log WHERE id <= ?1", [last_removed])?;
            set_meta(transaction, LAST_PURGED, &log_id)
        })
        .await
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn finds_the_limits_of_ranges() {
        assert_eq!(limits(&(..)), (0, i64::MAX));
        assert_eq!(limits(&(3..7)), (3, 6));
        assert_eq!(limits(&(3..=7)), (3, 7));
        assert_eq!(limits(&(0..0)), (0, -1));
        assert_eq!(limits(&(..u64::MAX)), (0, i64::MAX));
        assert_eq!(
            limits(&(Bound::Excluded(3), Bound::Unbounded)),
            (4, i64::MAX)
        );
        row_id(u64::MAX).unwrap_err();
    }
}
