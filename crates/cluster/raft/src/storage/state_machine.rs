//! Applies changes to the replicated state, and keeps its last snapshot.

use std::io;

use blcks_module::BoxError;
use futures_util::{Stream, TryStreamExt};
use openraft::alias::{LogIdOf, SnapshotMetaOf, SnapshotOf, StoredMembershipOf};
use openraft::storage::{EntryResponder, RaftStateMachine};
use openraft::{EntryPayload, OptionalSend, RaftSnapshotBuilder, Snapshot, StoredMembership};
use rusqlite::Connection;
use serde::{Deserialize, Serialize};

use super::{LAST_APPLIED, LAST_MEMBERSHIP, SNAPSHOT, Storage, get_meta, set_meta};
use crate::model::TypeConfig;
use crate::{Outcome, Payload};

#[derive(Serialize, Deserialize)]
struct StoredSnapshot {
    meta: SnapshotMetaOf<TypeConfig>,
    data: Payload,
}

impl RaftSnapshotBuilder<TypeConfig> for Storage {
    type SnapshotData = Payload;

    async fn build_snapshot(&mut self) -> io::Result<SnapshotOf<TypeConfig, Payload>> {
        let state = self.state.clone();
        let stored = self
            .write(move |transaction| {
                let (last_log_id, last_membership) = applied_state(transaction)?;
                let stored = StoredSnapshot {
                    meta: SnapshotMetaOf::<TypeConfig> {
                        last_log_id,
                        last_membership,
                    },
                    data: state.snapshot(transaction)?,
                };
                set_meta(transaction, SNAPSHOT, &stored)?;
                Ok(stored)
            })
            .await?;
        Ok(stored.into())
    }
}

impl From<StoredSnapshot> for SnapshotOf<TypeConfig, Payload> {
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
    type SnapshotData = Payload;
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
        let state = self.state.clone();
        let outcomes = self
            .write(move |transaction| {
                let mut outcomes = Vec::with_capacity(entries.len());
                for entry in &entries {
                    let mut outcome = Outcome::Applied;
                    match &entry.payload {
                        EntryPayload::Blank => {}
                        EntryPayload::Normal(change) => {
                            outcome = state.apply(transaction, change)?
                        }
                        EntryPayload::Membership(membership) => {
                            let membership =
                                StoredMembership::new(Some(entry.log_id), membership.clone());
                            set_meta(transaction, LAST_MEMBERSHIP, &membership)?;
                        }
                    }
                    outcomes.push(outcome);
                }
                if let Some(entry) = entries.last() {
                    set_meta(transaction, LAST_APPLIED, &entry.log_id)?;
                }
                Ok(outcomes)
            })
            .await?;

        // Only confirmed once the changes are on disk.
        for (responder, outcome) in responders.into_iter().zip(outcomes) {
            if let Some(responder) = responder {
                responder.send(outcome);
            }
        }
        Ok(())
    }

    async fn get_snapshot_builder(&mut self) -> Self {
        self.clone()
    }

    async fn install_snapshot(
        &mut self,
        meta: &SnapshotMetaOf<TypeConfig>,
        data: Payload,
    ) -> io::Result<()> {
        let state = self.state.clone();
        let stored = StoredSnapshot {
            meta: meta.clone(),
            data,
        };
        self.write(move |transaction| {
            state.restore(transaction, &stored.data)?;
            set_meta(transaction, LAST_APPLIED, &stored.meta.last_log_id)?;
            set_meta(transaction, LAST_MEMBERSHIP, &stored.meta.last_membership)?;
            set_meta(transaction, SNAPSHOT, &stored)
        })
        .await
    }

    async fn get_current_snapshot(
        &mut self,
    ) -> io::Result<Option<SnapshotOf<TypeConfig, Payload>>> {
        let stored: Option<StoredSnapshot> = self.read_meta(SNAPSHOT).await?;
        Ok(stored.map(Into::into))
    }
}
