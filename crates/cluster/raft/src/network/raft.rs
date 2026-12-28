//! Sends the messages of the Raft protocol to other nodes.

use std::time::Duration;

use openraft::alias::{SnapshotOf, VoteOf};
use openraft::errors::{NetworkError, RPCError, ReplicationClosed, StreamingError, Unreachable};
use openraft::network::RPCOption;
use openraft::raft::{
    AppendEntriesRequest, AppendError, AppendResult, SnapshotResponse, VoteRequest, VoteResponse,
};
use openraft::{OptionalSend, RaftNetworkFactory, RaftNetworkV2};
use tokio::time::timeout;

use super::{Peers, Request, Response};
use crate::key_value::Payload;
use crate::model::{Member, RaftId, TypeConfig};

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

pub(crate) struct PeerNetwork {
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

fn unexpected_response() -> RpcError {
    NetworkError::from_string("unexpected response").into()
}

impl RaftNetworkV2<TypeConfig> for PeerNetwork {
    type SnapshotData = Payload;

    async fn append_entries(
        &mut self,
        rpc: AppendEntriesRequest<TypeConfig>,
        option: RPCOption,
    ) -> Result<AppendResult<TypeConfig>, RpcError> {
        let limit = if rpc.entries.is_empty() {
            option.hard_ttl()
        } else {
            ENTRIES_TIMEOUT
        };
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
        snapshot: SnapshotOf<TypeConfig, Payload>,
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
