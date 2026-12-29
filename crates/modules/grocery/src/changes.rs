//! Tells which lists were changed (LIST-3).

use std::sync::Arc;

use tokio::sync::broadcast::{self, error::RecvError};

use crate::GroceryModule;

/// How many changes are kept for a client that is slower than the changes.
const BUFFER: usize = 256;

#[derive(Clone, Copy, Debug)]
struct Change {
    list: i64,
    /// Others saw the list until now, so everybody is told.
    was_unshared: bool,
}

pub(crate) struct Notifier(broadcast::Sender<Change>);

impl Default for Notifier {
    fn default() -> Self {
        Self(broadcast::Sender::new(BUFFER))
    }
}

impl Notifier {
    pub(crate) fn changed(&self, list: i64) {
        self.send(list, false);
    }

    pub(crate) fn unshared(&self, list: i64) {
        self.send(list, true);
    }

    fn send(&self, list: i64, was_unshared: bool) {
        // Only fails if nobody listens.
        let _ = self.0.send(Change { list, was_unshared });
    }
}

/// The changes since this was created.
pub struct ListChanges {
    module: Arc<GroceryModule>,
    user: String,
    changes: broadcast::Receiver<Change>,
    /// Was received, but it is not known yet whether it matters to the user.
    pending: Option<Change>,
}

impl ListChanges {
    pub(crate) fn new(module: Arc<GroceryModule>, user: &str) -> Self {
        Self {
            changes: module.notifier.0.subscribe(),
            module,
            user: user.to_string(),
            pending: None,
        }
    }

    /// The ID of the next list that was changed. `None` if changes were missed, so that the client has to
    /// load everything again. Can be cancelled without missing a change.
    pub async fn next(&mut self) -> Option<i64> {
        loop {
            let change = match self.pending {
                Some(change) => change,
                None => match self.changes.recv().await {
                    Ok(change) => *self.pending.insert(change),
                    Err(RecvError::Lagged(_) | RecvError::Closed) => return None,
                },
            };
            let sees = change.was_unshared
                || (self.module.sees_changes(&self.user, change.list).await).ok()?;
            self.pending = None;
            if sees {
                return Some(change.list);
            }
        }
    }
}
