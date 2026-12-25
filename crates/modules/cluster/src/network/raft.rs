//! Sends the messages of the Raft protocol to other nodes.

use std::time::Duration;

use openraft::alias::{EntryOf, SnapshotOf, VoteOf};
use openraft::errors::{NetworkError, RPCError, ReplicationClosed, StreamingError, Unreachable};
use openraft::network::RPCOption;
use openraft::raft::{
    AppendEntriesRequest, AppendError, AppendResult, SnapshotResponse, VoteRequest, VoteResponse,
};
use openraft::{EntryPayload, OptionalSend, RaftNetworkFactory, RaftNetworkV2};
use tokio::time::timeout;

use super::{Peers, Request, Response};
use crate::model::{Command, Data, Member, RaftId, TypeConfig};

/// Entries that are sent at once, so that slow connections are not blocked for long. A single entry
/// can be larger.
const MAX_ENTRIES_SIZE: usize = 1024 * 1024;
/// Openraft only allows the time between two heartbeats, which is not enough for large entries. They
/// would be sent again and again. If the connection is lost, it ends earlier.
const ENTRIES_TIMEOUT: Duration = Duration::from_secs(60);

type RpcError = RPCError<TypeConfig>;

impl RaftNetworkFactory<TypeConfig> for Peers {
    type Network = PeerNetwork;

    async fn new_client(&mut self, target: RaftId, _node: &Member) -> PeerNetwork {
        PeerNetwork {
            peers: self.clone(),
            target,
        }
    }
}

pub struct PeerNetwork {
    peers: Peers,
    target: RaftId,
}

impl PeerNetwork {
    async fn request(&self, request: Request, limit: Duration) -> Result<Response, RpcError> {
        // Connections are established independently of this, see `Node::keep_connected`.
        let peer = self
            .peers
            .get(self.target)
            .ok_or_else(|| Unreachable::from_string("not connected"))?;
        match timeout(limit, peer.request(request)).await {
            Ok(Ok(Response::Error(error))) => Err(NetworkError::from_string(error).into()),
            Ok(Ok(response)) => Ok(response),
            Ok(Err(error)) => Err(Unreachable::from_string(error).into()),
            Err(_) => Err(NetworkError::from_string("timed out").into()),
        }
    }
}

/// How many of the entries are sent at once, at least one.
fn count_to_send(entries: &[EntryOf<TypeConfig>]) -> usize {
    let mut size = 0;
    let fits = |entry: &&EntryOf<TypeConfig>| {
        size += match &entry.payload {
            EntryPayload::Normal(Command::Set { key, value }) => key.len() + value.len(),
            EntryPayload::Normal(Command::Delete { key }) => key.len(),
            EntryPayload::Blank | EntryPayload::Membership(_) => 0,
        };
        size <= MAX_ENTRIES_SIZE
    };
    entries.iter().take_while(fits).count().max(1)
}

fn unexpected_response() -> RpcError {
    NetworkError::from_string("unexpected response").into()
}

impl RaftNetworkV2<TypeConfig> for PeerNetwork {
    type SnapshotData = Data;

    async fn append_entries(
        &mut self,
        mut rpc: AppendEntriesRequest<TypeConfig>,
        option: RPCOption,
    ) -> Result<AppendResult<TypeConfig>, RpcError> {
        let limit = if rpc.entries.is_empty() {
            option.hard_ttl()
        } else {
            ENTRIES_TIMEOUT
        };
        // The rest is sent next, because the peer only confirms these.
        rpc.entries.truncate(count_to_send(&rpc.entries));
        match self.request(Request::Append(rpc), limit).await? {
            Response::Appended(log_id) => Ok(Ok(log_id)),
            Response::AppendConflict(log_id) => {
                Ok(Err(AppendError::Conflict { log_id, hint: None }))
            }
            Response::HigherVote(vote) => Ok(Err(AppendError::HigherVote(vote))),
            _ => Err(unexpected_response()),
        }
    }

    async fn vote(
        &mut self,
        rpc: VoteRequest<TypeConfig>,
        option: RPCOption,
    ) -> Result<VoteResponse<TypeConfig>, RpcError> {
        match self.request(Request::Vote(rpc), option.hard_ttl()).await? {
            Response::Vote(response) => Ok(response),
            _ => Err(unexpected_response()),
        }
    }

    async fn pre_vote(
        &mut self,
        rpc: VoteRequest<TypeConfig>,
        option: RPCOption,
    ) -> Result<VoteResponse<TypeConfig>, RpcError> {
        match self
            .request(Request::PreVote(rpc), option.hard_ttl())
            .await?
        {
            Response::Vote(response) => Ok(response),
            _ => Err(unexpected_response()),
        }
    }

    async fn full_snapshot(
        &mut self,
        vote: VoteOf<TypeConfig>,
        snapshot: SnapshotOf<TypeConfig, Data>,
        cancel: impl Future<Output = ReplicationClosed> + OptionalSend + 'static,
        option: RPCOption,
    ) -> Result<SnapshotResponse<TypeConfig>, StreamingError<TypeConfig>> {
        let request = Request::InstallSnapshot {
            vote,
            meta: snapshot.meta,
            data: snapshot.snapshot,
        };
        let response = tokio::select! {
            response = self.request(request, option.hard_ttl()) => response?,
            closed = cancel => return Err(closed.into()),
        };
        match response {
            Response::SnapshotInstalled(response) => Ok(response),
            _ => Err(unexpected_response().into()),
        }
    }
}

#[cfg(test)]
mod tests {
    use openraft::entry::RaftEntry;
    use openraft::testing::log_id;

    use super::*;

    #[test]
    fn limits_the_size_of_entries_that_are_sent_at_once() {
        let count = |sizes: &[usize]| {
            let entry = |(index, size): (usize, &usize)| {
                let command = Command::Set {
                    key: String::new(),
                    value: "x".repeat(*size),
                };
                EntryOf::<TypeConfig>::new_normal(log_id::<TypeConfig>(1, 1, index as u64), command)
            };
            let entries: Vec<_> = sizes.iter().enumerate().map(entry).collect();
            count_to_send(&entries)
        };
        assert_eq!(count(&[1, 1, 1]), 3);
        assert_eq!(count(&[MAX_ENTRIES_SIZE, 1]), 1);
        assert_eq!(count(&[MAX_ENTRIES_SIZE / 2, MAX_ENTRIES_SIZE / 2, 1]), 2);
        assert_eq!(count(&[MAX_ENTRIES_SIZE + 1, 1]), 1);
        assert_eq!(count(&[1, MAX_ENTRIES_SIZE]), 1);
    }
}
