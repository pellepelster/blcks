//! The replicated data, and its snapshots.

use std::io;

use blcks_module_api::BoxError;
use futures_util::{Stream, TryStreamExt};
use openraft::alias::{LogIdOf, SnapshotMetaOf, SnapshotOf, StoredMembershipOf};
use openraft::storage::{EntryResponder, RaftStateMachine};
use openraft::{EntryPayload, OptionalSend, RaftSnapshotBuilder, Snapshot, StoredMembership};
use rusqlite::Connection;
use serde::{Deserialize, Serialize};

use super::{LAST_APPLIED, LAST_MEMBERSHIP, SNAPSHOT, Storage, get_meta, set_meta};
use crate::model::{Command, Data, TypeConfig};

const SET: &str = "INSERT OR REPLACE INTO data (key, value) VALUES (?1, ?2)";

#[derive(Serialize, Deserialize)]
struct StoredSnapshot {
    meta: SnapshotMetaOf<TypeConfig>,
    data: Data,
}

impl RaftSnapshotBuilder<TypeConfig> for Storage {
    type SnapshotData = Data;

    async fn build_snapshot(&mut self) -> io::Result<SnapshotOf<TypeConfig, Data>> {
        let stored = self
            .write(|transaction| {
                let (last_log_id, last_membership) = applied_state(transaction)?;
                let mut data = Data::new();
                let mut select = transaction.prepare_cached("SELECT key, value FROM data")?;
                let mut rows = select.query([])?;
                while let Some(row) = rows.next()? {
                    data.insert(row.get(0)?, row.get(1)?);
                }
                let stored = StoredSnapshot {
                    meta: SnapshotMetaOf::<TypeConfig> {
                        last_log_id,
                        last_membership,
                    },
                    data,
                };
                set_meta(transaction, SNAPSHOT, &stored)?;
                Ok(stored)
            })
            .await?;
        Ok(stored.into())
    }
}

impl From<StoredSnapshot> for SnapshotOf<TypeConfig, Data> {
    fn from(stored: StoredSnapshot) -> Self {
        Snapshot {
            meta: stored.meta,
            snapshot: stored.data,
        }
    }
}

type AppliedState = (Option<LogIdOf<TypeConfig>>, StoredMembershipOf<TypeConfig>);

fn applied_state(connection: &Connection) -> Result<AppliedState, BoxError> {
    Ok((
        get_meta(connection, LAST_APPLIED)?,
        get_meta(connection, LAST_MEMBERSHIP)?.unwrap_or_default(),
    ))
}

impl RaftStateMachine<TypeConfig> for Storage {
    type SnapshotData = Data;
    type SnapshotBuilder = Self;

    async fn applied_state(&mut self) -> io::Result<AppliedState> {
        self.read(applied_state).await
    }

    async fn apply<Strm>(&mut self, entries: Strm) -> io::Result<()>
    where
        Strm: Stream<Item = io::Result<EntryResponder<TypeConfig>>> + Unpin + OptionalSend,
    {
        let entries: Vec<_> = entries.try_collect().await?;
        let (entries, responders): (Vec<_>, Vec<_>) = entries.into_iter().unzip();
        self.write(move |transaction| {
            let mut set = transaction.prepare_cached(SET)?;
            let mut delete = transaction.prepare_cached("DELETE FROM data WHERE key = ?1")?;
            for entry in &entries {
                match &entry.payload {
                    EntryPayload::Blank => {}
                    EntryPayload::Normal(Command::Set { key, value }) => {
                        set.execute((key, value))?;
                    }
                    EntryPayload::Normal(Command::Delete { key }) => {
                        delete.execute([key])?;
                    }
                    EntryPayload::Membership(membership) => {
                        let membership =
                            StoredMembership::new(Some(entry.log_id), membership.clone());
                        set_meta(transaction, LAST_MEMBERSHIP, &membership)?;
                    }
                }
            }
            if let Some(entry) = entries.last() {
                set_meta(transaction, LAST_APPLIED, &entry.log_id)?;
            }
            Ok(())
        })
        .await?;

        // Only confirmed once the changes are on disk.
        for responder in responders.into_iter().flatten() {
            responder.send(());
        }
        Ok(())
    }

    async fn get_snapshot_builder(&mut self) -> Self {
        self.clone()
    }

    async fn install_snapshot(
        &mut self,
        meta: &SnapshotMetaOf<TypeConfig>,
        data: Data,
    ) -> io::Result<()> {
        let stored = StoredSnapshot {
            meta: meta.clone(),
            data,
        };
        self.write(move |transaction| {
            transaction.execute("DELETE FROM data", [])?;
            let mut set = transaction.prepare_cached(SET)?;
            for (key, value) in &stored.data {
                set.execute((key, value))?;
            }
            set_meta(transaction, LAST_APPLIED, &stored.meta.last_log_id)?;
            set_meta(transaction, LAST_MEMBERSHIP, &stored.meta.last_membership)?;
            set_meta(transaction, SNAPSHOT, &stored)
        })
        .await
    }

    async fn get_current_snapshot(&mut self) -> io::Result<Option<SnapshotOf<TypeConfig, Data>>> {
        let stored: Option<StoredSnapshot> = self.read_meta(SNAPSHOT).await?;
        Ok(stored.map(Into::into))
    }
}
