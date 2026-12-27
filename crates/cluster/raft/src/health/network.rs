//! Tells which nodes of the cluster can be reached, and whether the cluster can work.

use std::collections::{BTreeMap, BTreeSet};
use std::sync::Arc;
use std::time::{Duration, Instant};

use blcks_module::{Health, HealthStatus};
use futures_util::future::join_all;
use schemars::JsonSchema;
use serde::Serialize;
use tokio::time::timeout;
use uuid::Uuid;

use crate::model::{Member, PeerAddress, RaftId};
use crate::network::{Direction, Peer, RaftState, Request, Response};
use crate::node::Node;

const HEALTH_TIMEOUT: Duration = Duration::from_secs(2);

#[derive(Clone, Copy, Debug, PartialEq, Serialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
pub(crate) enum Reachability {
    /// The node that answers the request.
    #[serde(rename = "self")]
    Local,
    /// Has answered over a direct connection.
    Direct,
    /// Has no working connection to this node, but to one that this node can reach.
    Indirect,
    Unreachable,
}

#[derive(Debug, Serialize, JsonSchema)]
pub struct NetworkHealth {
    /// Healthy if everything is connected as expected, degraded if the cluster works, but some nodes
    /// or connections are down. If it is unavailable, changes are not possible, because there is no
    /// reachable leader or majority.
    pub(crate) status: HealthStatus,
    pub(crate) node_id: String,
    /// Null until the cluster was created.
    pub(crate) cluster_id: Option<Uuid>,
    pub(crate) leader: Option<String>,
    pub(crate) quorum: Quorum,
    pub(crate) nodes: Vec<NodeHealth>,
}

#[derive(Debug, PartialEq, Serialize, JsonSchema)]
pub(crate) struct Quorum {
    pub(crate) voters: usize,
    pub(crate) reachable_voters: usize,
    /// Whether the reachable voters are a majority.
    pub(crate) available: bool,
}

/// What the node that answers knows about another one, or about itself.
#[derive(Debug, Serialize, JsonSchema)]
pub(crate) struct NodeHealth {
    pub(crate) id: String,
    pub(crate) address: Option<PeerAddress>,
    pub(crate) voter: bool,
    pub(crate) reachability: Reachability,
    /// Nodes that are connected to this one, if it is only reachable indirectly.
    pub(crate) reachable_via: Vec<String>,
    pub(crate) connections: Vec<ConnectionHealth>,
    /// Only known for direct connections.
    pub(crate) round_trip_ms: Option<f64>,
    pub(crate) error: Option<String>,
    /// Only known for nodes that have answered.
    pub(crate) raft: Option<RaftHealth>,
    /// How many log entries the node still has to apply, compared to the most recent node.
    pub(crate) entries_behind: Option<u64>,
}

#[derive(Debug, Serialize, JsonSchema)]
pub(crate) struct ConnectionHealth {
    pub(crate) direction: Direction,
    pub(crate) remote_address: String,
    pub(crate) connected_seconds: u64,
}

/// The state of Raft as a node reports it, with the names of the nodes.
#[derive(Debug, Serialize, JsonSchema)]
pub(crate) struct RaftHealth {
    pub(crate) role: String,
    pub(crate) term: u64,
    pub(crate) leader: Option<String>,
    pub(crate) last_log_index: Option<u64>,
    pub(crate) last_applied: Option<u64>,
    pub(crate) connected_to: BTreeSet<String>,
}

impl RaftHealth {
    fn new(state: RaftState, name: impl Fn(RaftId) -> String) -> Self {
        Self {
            role: state.role,
            term: state.term,
            leader: state.leader.map(&name),
            last_log_index: state.last_log_index,
            last_applied: state.last_applied,
            connected_to: state.connected_to.into_iter().map(name).collect(),
        }
    }
}

struct Answer {
    raft: RaftState,
    round_trip: Option<Duration>,
}

impl Node {
    /// Whether the cluster works. Asks all connected nodes for their state.
    pub async fn health(&self) -> Health {
        let health = check_network(self).await;
        Health::new(health.status, health)
    }
}

/// Asks all connected nodes for their state.
pub(crate) async fn check_network(node: &Node) -> NetworkHealth {
    let metrics = node.metrics();
    let membership = metrics.membership_config.membership();
    let ask_all = membership
        .nodes()
        .map(|(id, _)| async { (*id, ask(node, *id).await) });
    let answers = join_all(ask_all).await.into_iter().collect();
    let mut health = assess(
        node.id,
        &membership.nodes().map(|(id, m)| (*id, m.clone())).collect(),
        membership.get_joint_config(),
        answers,
        |id| node.node_id_of(id),
        |id| connections(node, id),
    );
    // Not always a member itself, e.g. before it has joined.
    health.node_id = node.node_id().to_string();
    health.cluster_id = node.storage.cluster_id().await.ok().flatten();
    if node.raft_error().is_some() {
        health.status = HealthStatus::Unavailable;
    }
    health
}

fn connections(node: &Node, id: RaftId) -> Vec<ConnectionHealth> {
    let connections = node.peers.connections(id);
    let connection = |peer: &Arc<Peer>| ConnectionHealth {
        direction: peer.info.direction,
        remote_address: peer.info.remote_address.to_string(),
        connected_seconds: peer.connected_since.elapsed().as_secs(),
    };
    connections.iter().map(connection).collect()
}

async fn ask(node: &Node, id: RaftId) -> Result<Answer, String> {
    if node.id == id {
        return match node.raft_error() {
            None => Ok(Answer {
                raft: node.raft_state(),
                round_trip: None,
            }),
            Some(error) => Err(format!("Raft has stopped: {error}")),
        };
    }
    let peer = node.peers.get(id).ok_or("not connected")?;
    let start = Instant::now();
    match timeout(HEALTH_TIMEOUT, peer.request(Request::Health)).await {
        Ok(Ok(Response::Health(raft))) => Ok(Answer {
            raft,
            round_trip: Some(start.elapsed()),
        }),
        Ok(Ok(_)) => Err("unexpected response".to_string()),
        Ok(Err(error)) => Err(error.to_string()),
        Err(_) => Err(format!(
            "no response within {} seconds",
            HEALTH_TIMEOUT.as_secs()
        )),
    }
}

fn assess(
    own_id: RaftId,
    members: &BTreeMap<RaftId, Member>,
    voter_sets: &[BTreeSet<RaftId>],
    mut answers: BTreeMap<RaftId, Result<Answer, String>>,
    name: impl Fn(RaftId) -> String,
    connections: impl Fn(RaftId) -> Vec<ConnectionHealth>,
) -> NetworkHealth {
    let reports: BTreeMap<_, _> = answers
        .iter()
        .filter_map(|(id, answer)| Some((*id, answer.as_ref().ok()?.raft.clone())))
        .collect();
    // Nodes that were cut off can still believe in an old leader, but only in an older term.
    let leader = reports
        .values()
        .filter(|report| report.leader.is_some())
        .max_by_key(|report| report.term)
        .and_then(|report| report.leader);
    let newest_entry = reports.values().filter_map(|r| r.last_log_index).max();
    let own_address = members.get(&own_id).and_then(|own| own.address.as_ref());

    let mut reachable = BTreeSet::new();
    let mut all_as_expected = true;
    let mut nodes = Vec::new();
    for (&id, member) in members {
        let (answer, error) = match answers.remove(&id) {
            Some(Ok(answer)) => (Some(answer), None),
            Some(Err(error)) => (None, Some(error)),
            None => (None, Some("not asked".to_string())),
        };
        let mut reachable_via = BTreeSet::new();
        if answer.is_none() && id != own_id {
            let others = reports.iter().filter(|(other, _)| **other != own_id);
            let connected = others.filter(|(_, report)| report.connected_to.contains(&id));
            reachable_via.extend(connected.map(|(other, _)| name(*other)));
        }
        let reachability = if id == own_id {
            Reachability::Local
        } else if answer.is_some() {
            Reachability::Direct
        } else if !reachable_via.is_empty() {
            Reachability::Indirect
        } else {
            Reachability::Unreachable
        };
        if answer.is_some() || !reachable_via.is_empty() {
            reachable.insert(id);
        }
        all_as_expected &= match reachability {
            Reachability::Local | Reachability::Direct => true,
            // Two nodes that both can not be connected to never have a direct connection.
            Reachability::Indirect => own_address.is_none() && member.address.is_none(),
            Reachability::Unreachable => false,
        };
        let round_trip = answer.as_ref().and_then(|answer| answer.round_trip);
        let raft = answer.map(|answer| answer.raft);
        nodes.push(NodeHealth {
            id: name(id),
            address: member.address.clone(),
            voter: voter_sets.iter().any(|voters| voters.contains(&id)),
            reachability,
            reachable_via: reachable_via.into_iter().collect(),
            connections: connections(id),
            round_trip_ms: round_trip.map(|duration| duration.as_secs_f64() * 1000.0),
            error,
            entries_behind: raft.as_ref().and_then(|raft| {
                Some(newest_entry?.saturating_sub(raft.last_applied.unwrap_or(0)))
            }),
            raft: raft.map(|raft| RaftHealth::new(raft, &name)),
        });
    }
    nodes.sort_by(|a, b| a.id.cmp(&b.id));

    let voters: BTreeSet<_> = voter_sets.iter().flatten().copied().collect();
    let quorum = Quorum {
        voters: voters.len(),
        reachable_voters: voters.intersection(&reachable).count(),
        // There are two sets of voters while they are being changed, and both have to agree.
        available: !voters.is_empty()
            && voter_sets
                .iter()
                .all(|voters| voters.intersection(&reachable).count() > voters.len() / 2),
    };
    let status = if !quorum.available || !leader.is_some_and(|id| reachable.contains(&id)) {
        HealthStatus::Unavailable
    } else if all_as_expected {
        HealthStatus::Healthy
    } else {
        HealthStatus::Degraded
    };

    NetworkHealth {
        status,
        node_id: name(own_id),
        cluster_id: None,
        leader: leader.map(name),
        quorum,
        nodes,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    type Answers = BTreeMap<u64, Result<Answer, String>>;

    fn members(addresses: [bool; 3]) -> BTreeMap<u64, Member> {
        let member = |(id, reachable): (u64, bool)| {
            let member = Member {
                node_id: id.to_string(),
                address: reachable.then(|| "host:1".parse().unwrap()),
            };
            (id, member)
        };
        [1, 2, 3].into_iter().zip(addresses).map(member).collect()
    }

    fn answer(term: u64, leader: Option<u64>, connected_to: &[u64]) -> Result<Answer, String> {
        Ok(Answer {
            raft: RaftState {
                role: "follower".to_string(),
                term,
                leader,
                last_log_index: Some(5),
                last_applied: Some(5),
                connected_to: connected_to.iter().copied().collect(),
            },
            round_trip: None,
        })
    }

    fn no_answer() -> Result<Answer, String> {
        Err("not connected".to_string())
    }

    fn check(addresses: [bool; 3], voters: &[u64], answers: Answers) -> NetworkHealth {
        let voters = [voters.iter().copied().collect()];
        let name = |id: u64| id.to_string();
        assess(1, &members(addresses), &voters, answers, name, |_| vec![])
    }

    #[test]
    fn healthy_if_all_nodes_answer() {
        let answers = Answers::from([
            (1, answer(1, Some(1), &[2, 3])),
            (2, answer(1, Some(1), &[1, 3])),
            (3, answer(1, Some(1), &[1, 2])),
        ]);
        let health = check([true; 3], &[1, 2, 3], answers);
        assert_eq!(health.status, HealthStatus::Healthy);
        assert_eq!(health.leader.as_deref(), Some("1"));
    }

    #[test]
    fn degraded_if_a_minority_is_unreachable() {
        let answers = Answers::from([
            (1, answer(1, Some(1), &[2])),
            (2, answer(1, Some(1), &[1])),
            (3, no_answer()),
        ]);
        let health = check([true; 3], &[1, 2, 3], answers);
        assert_eq!(health.status, HealthStatus::Degraded);
        assert_eq!(health.nodes[2].reachability, Reachability::Unreachable);
    }

    #[test]
    fn unavailable_without_a_majority() {
        let answers = Answers::from([
            (1, answer(1, Some(1), &[])),
            (2, no_answer()),
            (3, no_answer()),
        ]);
        let health = check([true; 3], &[1, 2, 3], answers);
        assert_eq!(health.status, HealthStatus::Unavailable);
        assert!(!health.quorum.available);
    }

    #[test]
    fn unavailable_if_the_leader_is_unreachable() {
        let answers = Answers::from([
            (1, answer(1, Some(3), &[2])),
            (2, answer(1, Some(3), &[1])),
            (3, no_answer()),
        ]);
        let health = check([true; 3], &[1, 2, 3], answers);
        assert!(health.quorum.available);
        assert_eq!(health.status, HealthStatus::Unavailable);
    }

    #[test]
    fn nodes_behind_different_nats_are_expected_to_be_indirect() {
        let answers = || {
            Answers::from([
                (1, answer(1, Some(2), &[2])),
                (2, answer(1, Some(2), &[1, 3])),
                (3, no_answer()),
            ])
        };
        let health = check([false, true, false], &[2], answers());
        assert_eq!(health.nodes[2].reachability, Reachability::Indirect);
        assert_eq!(health.nodes[2].reachable_via, ["2"]);
        assert_eq!(health.status, HealthStatus::Healthy);

        let health = check([false, true, true], &[2, 3], answers());
        assert_eq!(health.status, HealthStatus::Degraded);
    }

    #[test]
    fn prefers_the_leader_of_the_latest_term() {
        let answers = Answers::from([
            (1, answer(1, Some(1), &[2, 3])),
            (2, answer(2, Some(3), &[1, 3])),
            (3, answer(2, Some(3), &[1, 2])),
        ]);
        let health = check([true; 3], &[1, 2, 3], answers);
        assert_eq!(health.leader.as_deref(), Some("3"));
    }
}
