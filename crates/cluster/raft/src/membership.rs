//! Adds nodes to the cluster, and keeps its members connected.

use std::collections::{BTreeMap, BTreeSet};
use std::sync::Arc;
use std::time::Duration;

use blcks_module::BoxError;
use openraft::async_runtime::WatchReceiver;
use openraft::{ChangeMembers, Membership};
use tokio::time::sleep;
use uuid::Uuid;

use super::Node;
use super::node::JOIN_TIMEOUT;
use crate::model::{Member, RaftId};
use crate::network::{Request, Response};

const JOIN_INTERVAL: Duration = Duration::from_millis(500);

#[derive(Debug, thiserror::Error)]
#[error(
    "another node of the cluster already has the ID {0}, use --controller-id to choose a different one"
)]
pub(crate) struct DuplicateNodeId(String);

impl Node {
    /// Nodes that others can connect to get a vote. All others only receive the data, because
    /// they could not reach each other to elect a leader.
    pub(super) async fn add_member(
        &self,
        id: RaftId,
        cluster_id: Option<Uuid>,
        member: Member,
    ) -> Result<Response, BoxError> {
        let guard = self.membership_change.lock().await;
        let metrics = self.metrics();
        let own_cluster_id = self.storage.cluster_id().await?;
        let (Some(own_cluster_id), true) =
            (own_cluster_id, metrics.current_leader == Some(self.id))
        else {
            let members = metrics.membership_config.nodes();
            return Ok(Response::NotLeader {
                members: members.filter_map(|(_, m)| m.address.clone()).collect(),
            });
        };

        let membership = self.membership().await?;
        if membership
            .nodes()
            .any(|(other, m)| *other != id && m.node_id == member.node_id)
        {
            return Ok(Response::DuplicateNodeId);
        }
        match cluster_id {
            None => return Ok(Response::ClusterId(own_cluster_id)),
            Some(cluster_id) if cluster_id != own_cluster_id => {
                return Err("the node belongs to a different cluster".into());
            }
            Some(_) => {}
        }
        let mut last_entry = metrics.last_log_index;
        match membership.get_node(&id) {
            None => {
                let added = self.raft.add_learner(id, member.clone(), false).await?;
                // The metrics do not list the new member before this entry.
                last_entry = last_entry.max(Some(added.log_id.index()));
                println!("node {} joined the cluster", member.node_id);
            }
            Some(current) if *current != member => {
                let nodes = BTreeMap::from([(id, member.clone())]);
                self.change_membership(ChangeMembers::SetNodes(nodes))
                    .await?;
            }
            Some(_) => {}
        }

        let can_vote = member.address.is_some();
        if can_vote == is_voter(&membership, id) {
            return Ok(Response::Joined);
        }
        let ids = BTreeSet::from([id]);
        if can_vote {
            // Without all data, it could prevent that changes are confirmed. Others can be added
            // while it is waited for.
            drop(guard);
            (self.raft.wait(Some(JOIN_TIMEOUT)))
                .replication(id, last_entry, u64::MAX)
                .await?;
            let _guard = self.membership_change.lock().await;
            self.change_membership(ChangeMembers::AddVoterIds(ids))
                .await?;
        } else if membership.voter_ids().count() > 1 {
            self.change_membership(ChangeMembers::RemoveVoters(ids))
                .await?;
        }
        Ok(Response::Joined)
    }

    /// Nodes that lose their vote stay members.
    async fn change_membership(
        &self,
        change: ChangeMembers<RaftId, Member>,
    ) -> Result<(), BoxError> {
        self.raft.change_membership(change, true).await?;
        Ok(())
    }

    /// Not taken from the metrics, because they can miss a change that was just made.
    async fn membership(&self) -> Result<Membership<RaftId, Member>, BoxError> {
        let membership = self
            .raft
            .with_raft_state(|state| state.membership_state.effective().membership().clone())
            .await?;
        Ok(membership)
    }

    /// Whether the cluster lists this node the way it was started.
    fn is_member(&self) -> bool {
        let membership = self.metrics().membership_config;
        // The only voter always keeps its vote.
        let can_vote = self.member.address.is_some() || membership.voter_ids().count() == 1;
        membership.get_node(&self.id) == Some(&self.member)
            && can_vote == is_voter(membership.membership(), self.id)
    }

    /// Returns once the cluster has accepted this node.
    pub(super) async fn join_cluster(self: Arc<Self>) -> Result<(), DuplicateNodeId> {
        let mut last_error = String::new();
        loop {
            let mut errors = Vec::new();
            let mut ask_again = false;
            let cluster_id = self.storage.cluster_id().await.unwrap_or_else(|error| {
                errors.push(error.to_string());
                None
            });
            // Also covers this node itself, in case it is the leader and was started with other options.
            let request = || Request::Join {
                id: self.id,
                cluster_id,
                member: self.member.clone(),
            };
            let mut responses = Vec::new();
            if self.metrics().current_leader == Some(self.id) {
                if self.is_member() {
                    return Ok(());
                }
                responses.push(self.handle(request()).await);
            } else {
                for peer in self.peers.all() {
                    if let Ok(response) = peer.request(request()).await {
                        responses.push(response);
                    }
                }
            }
            for response in responses {
                match response {
                    Response::Joined => {
                        if let Some(cluster_id) = cluster_id {
                            println!("member of cluster {cluster_id}");
                        }
                        return Ok(());
                    }
                    Response::ClusterId(cluster_id) => {
                        match self.storage.set_cluster_id(cluster_id).await {
                            Ok(()) => ask_again = true,
                            Err(error) => errors.push(error.to_string()),
                        }
                    }
                    Response::NotLeader { members } => {
                        for address in members {
                            self.connect_to_member(address);
                        }
                    }
                    Response::DuplicateNodeId => {
                        return Err(DuplicateNodeId(self.member.node_id.clone()));
                    }
                    Response::Error(error) => errors.push(error),
                    _ => errors.push("unexpected response".to_string()),
                }
            }
            let error = errors.join(", ");
            if !error.is_empty() && error != last_error {
                eprintln!("could not join the cluster yet, will keep trying: {error}");
                last_error = error;
            }
            if !ask_again {
                sleep(JOIN_INTERVAL).await;
            }
        }
    }

    /// Any member can become the leader, so all of them need to be connected.
    pub(super) async fn connect_to_members(self: Arc<Self>) {
        let mut metrics = self.raft.metrics();
        let mut last_leader = None;
        loop {
            let (addresses, leader): (Vec<_>, _) = {
                let metrics = metrics.borrow_watched();
                let nodes = metrics.membership_config.nodes();
                (
                    nodes
                        .filter(|(id, _)| **id != self.id)
                        .filter_map(|(_, member)| member.address.clone())
                        .collect(),
                    metrics.current_leader,
                )
            };
            for address in addresses {
                self.connect_to_member(address);
            }
            if leader != last_leader {
                match leader {
                    Some(id) if id == self.id => println!("this node is the leader"),
                    Some(id) => println!("node {} is the leader", self.node_id_of(id)),
                    None => println!("there is no leader"),
                }
                last_leader = leader;
            }
            if metrics.changed().await.is_err() {
                return;
            }
        }
    }
}

fn is_voter(membership: &Membership<RaftId, Member>, id: RaftId) -> bool {
    membership.voter_ids().any(|voter| voter == id)
}
