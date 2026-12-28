//! Changes of the replicated data, and the requests of other nodes.

use std::time::Duration;

use blcks_module::BoxError;
use openraft::Snapshot;
use openraft::errors::{ClientWriteError, RaftError};
use openraft::raft::AppendError;
use tokio::time::timeout;

use super::{JOIN_TIMEOUT, Node};
use crate::key_value::{Payload, state};
use crate::model::TypeConfig;
use crate::network::{Request, Response};

const WRITE_TIMEOUT: Duration = Duration::from_secs(10);

#[derive(Debug, thiserror::Error)]
pub enum WriteError {
    #[error("there is currently no reachable leader")]
    NoLeader,
    #[error("no majority confirmed the change, it may or may not be applied later")]
    Unconfirmed,
    /// Nothing was changed.
    #[error("the value was changed by others at the same time")]
    Changed,
    #[error("{0}")]
    Failed(String),
}

impl Node {
    /// Applies a change on all nodes, returns once a majority has stored it.
    pub(crate) async fn write(&self, change: Payload) -> Result<(), WriteError> {
        let write = async {
            let leader = match self.raft.client_write(change.clone()).await {
                Ok(response) => return written(response.data),
                Err(RaftError::APIError(ClientWriteError::ForwardToLeader(forward))) => {
                    forward.leader_id
                }
                Err(error) => return Err(write_error(error)),
            };
            let leader = leader
                .and_then(|id| self.peers.get(id))
                .ok_or(WriteError::NoLeader)?;
            match leader.request(Request::Write(change)).await {
                Ok(Response::Written) => Ok(()),
                Ok(Response::Changed) => Err(WriteError::Changed),
                Ok(Response::NoLeader) => Err(WriteError::NoLeader),
                Ok(Response::Unconfirmed) => Err(WriteError::Unconfirmed),
                Ok(Response::Error(error)) => Err(WriteError::Failed(error)),
                Ok(_) => Err(WriteError::Failed("unexpected response".to_string())),
                Err(_) => Err(WriteError::Unconfirmed),
            }
        };
        timeout(WRITE_TIMEOUT, write)
            .await
            .unwrap_or(Err(WriteError::Unconfirmed))
    }

    pub(crate) async fn handle(&self, request: Request) -> Response {
        let result: Result<Response, BoxError> = async {
            Ok(match request {
                Request::Append(rpc) => match self.raft.append_entries(rpc).await? {
                    Ok(log_id) => Response::Appended(log_id),
                    Err(AppendError::Conflict { log_id, .. }) => Response::AppendConflict(log_id),
                    Err(AppendError::HigherVote(vote)) => Response::HigherVote(vote),
                },
                Request::Vote(rpc) => Response::Vote(self.raft.vote(rpc).await?),
                Request::PreVote(rpc) => Response::Vote(self.raft.pre_vote(rpc).await?),
                Request::InstallSnapshot { vote, meta, data } => {
                    let snapshot = Snapshot {
                        meta,
                        snapshot: data,
                    };
                    let response = self.raft.install_full_snapshot(vote, snapshot).await?;
                    Response::SnapshotInstalled(response)
                }
                Request::Join {
                    id,
                    cluster_id,
                    member,
                } => timeout(JOIN_TIMEOUT, self.add_member(id, cluster_id, member)).await??,
                Request::Write(change) => {
                    // Once it is in the log, no node could ever continue after it.
                    state::check(&change)?;
                    let result = self.raft.client_write(change).await;
                    match result.map_err(write_error).and_then(|r| written(r.data)) {
                        Ok(()) => Response::Written,
                        Err(WriteError::Changed) => Response::Changed,
                        Err(WriteError::NoLeader) => Response::NoLeader,
                        Err(WriteError::Unconfirmed) => Response::Unconfirmed,
                        Err(WriteError::Failed(error)) => Response::Error(error),
                    }
                }
                Request::Health => Response::Health(self.raft_state()),
                Request::Status { nodes } => Response::Status(self.status.answer(&nodes)),
            })
        }
        .await;
        result.unwrap_or_else(|error| Response::Error(error.to_string()))
    }
}

fn written(changed: bool) -> Result<(), WriteError> {
    if changed {
        Ok(())
    } else {
        Err(WriteError::Changed)
    }
}

/// Only tells that a change failed if it is certain that it is never applied.
fn write_error(error: RaftError<TypeConfig, ClientWriteError<TypeConfig>>) -> WriteError {
    match error {
        RaftError::APIError(ClientWriteError::ForwardToLeader(_)) => WriteError::NoLeader,
        // The change was already in the log. Another leader could have it too, and confirm it.
        RaftError::APIError(ClientWriteError::LogEntryDiscarded(_)) | RaftError::Fatal(_) => {
            WriteError::Unconfirmed
        }
        RaftError::APIError(error) => WriteError::Failed(error.to_string()),
    }
}

#[cfg(test)]
mod tests {
    use openraft::errors::{EmptyMembership, Fatal, ForwardToLeader};

    use super::*;

    #[test]
    fn a_change_that_could_still_be_applied_has_not_failed() {
        let error = |error| write_error(RaftError::APIError(error));
        let forward = ForwardToLeader::empty;
        let not_written = error(ClientWriteError::ForwardToLeader(forward()));
        assert!(matches!(not_written, WriteError::NoLeader));
        let discarded = error(ClientWriteError::LogEntryDiscarded(forward()));
        assert!(matches!(discarded, WriteError::Unconfirmed));
        let stopped = write_error(RaftError::Fatal(Fatal::Stopped));
        assert!(matches!(stopped, WriteError::Unconfirmed));
        let rejected = error(ClientWriteError::ChangeMembershipError(
            EmptyMembership {}.into(),
        ));
        assert!(matches!(rejected, WriteError::Failed(_)));
    }
}
