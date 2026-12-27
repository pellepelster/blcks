//! Holds the health of all nodes of the cluster, and refreshes it regularly.
//!
//! The nodes ask each other directly, so it also works without a leader or a majority. Nothing of it is
//! stored on disk.

use std::collections::{BTreeMap, BTreeSet};
use std::sync::Mutex;
use std::time::{Duration, Instant};

use blcks_core::{HealthReport, ModuleHealth, NodeHealth};
use blcks_module::HealthStatus;
use futures_util::future::join_all;
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use tokio::time::{MissedTickBehavior, interval, timeout};

use crate::model::RaftId;
use crate::network::{Request, Response};
use crate::node::Node;

pub(crate) const REFRESH_INTERVAL: Duration = Duration::from_secs(10);
/// Nodes answer from memory, so they do not need long.
const STATUS_TIMEOUT: Duration = Duration::from_secs(2);

/// What a node knows about the health of a node, as it is sent to others.
#[derive(Clone, Debug, Serialize, Deserialize)]
pub(crate) struct StatusEntry {
    pub(crate) id: RaftId,
    pub(crate) report: HealthReport,
    /// Not a time of day, because the clocks of two nodes can differ.
    pub(crate) age_ms: u64,
    /// Why there is no newer report.
    pub(crate) error: Option<String>,
}

/// The last known health of a node.
#[derive(Debug, Serialize, JsonSchema)]
pub struct NodeStatus {
    pub(crate) id: String,
    /// Whether it is the node that tells this.
    #[serde(rename = "self")]
    pub is_self: bool,
    /// The worst one of its modules, null if the node never answered.
    pub status: Option<HealthStatus>,
    /// By the key of the module, e.g. its type, empty if the node never answered.
    pub modules: BTreeMap<String, ModuleHealth>,
    pub age_seconds: Option<u64>,
    /// The node that passed on the report, if it did not come directly.
    pub(crate) via: Option<String>,
    /// Why there is no newer report.
    pub error: Option<String>,
}

struct Held {
    report: HealthReport,
    received: Instant,
    age_when_received: Duration,
    via: Option<RaftId>,
}

impl Held {
    fn new(entry: &StatusEntry, via: Option<RaftId>) -> Self {
        Self {
            report: entry.report.clone(),
            received: Instant::now(),
            age_when_received: Duration::from_millis(entry.age_ms),
            via,
        }
    }

    fn age(&self) -> Duration {
        self.received
            .elapsed()
            .saturating_add(self.age_when_received)
    }
}

#[derive(Default)]
struct Entry {
    held: Option<Held>,
    error: Option<String>,
}

/// The answers of all connected members.
type Answers = BTreeMap<RaftId, Result<Vec<StatusEntry>, String>>;

pub(crate) struct StatusService {
    own_id: RaftId,
    /// Of the modules of this node.
    health: NodeHealth,
    entries: Mutex<BTreeMap<RaftId, Entry>>,
}

impl StatusService {
    pub(crate) fn new(own_id: RaftId, health: NodeHealth) -> Self {
        Self {
            own_id,
            health,
            entries: Mutex::default(),
        }
    }

    /// The reports of these nodes, as far as they are known. Only contains what this node got directly,
    /// so that old reports are not passed around forever.
    pub(crate) fn answer(&self, nodes: &[RaftId]) -> Vec<StatusEntry> {
        let entries = self.entries.lock().unwrap();
        let answer = |id: &RaftId| {
            let entry = entries.get(id)?;
            let held = entry.held.as_ref().filter(|held| held.via.is_none())?;
            Some(StatusEntry {
                id: *id,
                report: held.report.clone(),
                age_ms: u64::try_from(held.age().as_millis()).unwrap_or(u64::MAX),
                error: entry.error.clone(),
            })
        };
        nodes.iter().filter_map(answer).collect()
    }

    async fn check_own(&self) {
        let own = StatusEntry {
            id: self.own_id,
            report: self.health.check().await,
            age_ms: 0,
            error: None,
        };
        let entry = Entry {
            held: Some(Held::new(&own, None)),
            error: None,
        };
        self.entries.lock().unwrap().insert(self.own_id, entry);
    }

    /// Members without an answer are not connected to this node.
    fn update(&self, members: &BTreeSet<RaftId>, answers: &Answers) {
        let mut entries = self.entries.lock().unwrap();
        entries.retain(|id, _| *id == self.own_id || members.contains(id));
        for &id in members.iter().filter(|id| **id != self.own_id) {
            let entry = entries.entry(id).or_default();
            match answers.get(&id) {
                Some(Ok(answer)) => match answer.iter().find(|status| status.id == id) {
                    Some(status) => {
                        entry.held = Some(Held::new(status, None));
                        entry.error = None;
                    }
                    None => entry.error = Some("it has no report yet".to_string()),
                },
                Some(Err(error)) => entry.error = Some(error.clone()),
                None => match newest(id, answers) {
                    Some((via, status)) => {
                        let received = Held::new(status, Some(via));
                        if (entry.held.as_ref()).is_none_or(|held| received.age() < held.age()) {
                            entry.held = Some(received);
                        }
                        entry.error = status.error.clone();
                    }
                    None => entry.error = Some("not connected".to_string()),
                },
            }
        }
    }

    fn list(&self, members: &BTreeSet<RaftId>, name: impl Fn(RaftId) -> String) -> Vec<NodeStatus> {
        let entries = self.entries.lock().unwrap();
        let status = |id: &RaftId| {
            let entry = entries.get(id);
            let held = entry.and_then(|entry| entry.held.as_ref());
            NodeStatus {
                id: name(*id),
                is_self: *id == self.own_id,
                status: held.map(|held| held.report.status),
                modules: held.map_or_else(BTreeMap::new, |held| held.report.modules.clone()),
                age_seconds: held.map(|held| held.age().as_secs()),
                via: held.and_then(|held| held.via).map(&name),
                error: match entry {
                    Some(entry) => entry.error.clone(),
                    None => Some("not checked yet".to_string()),
                },
            }
        };
        let mut nodes: Vec<_> = members.iter().map(status).collect();
        nodes.sort_by(|a, b| a.id.cmp(&b.id));
        nodes
    }
}

/// The newest report of a node that others have, and who has it.
fn newest(id: RaftId, answers: &Answers) -> Option<(RaftId, &StatusEntry)> {
    let answers = answers
        .iter()
        .filter_map(|(peer, answer)| Some((*peer, answer.as_ref().ok()?)));
    answers
        .flat_map(|(peer, answer)| answer.iter().map(move |status| (peer, status)))
        .filter(|(_, status)| status.id == id)
        .min_by_key(|(_, status)| status.age_ms)
}

impl Node {
    /// The last known health of all members, and of this node. Does not ask them.
    pub fn cluster_health(&self) -> Vec<NodeStatus> {
        let mut nodes = self.member_ids();
        // Not always a member itself, e.g. before it has joined.
        nodes.insert(self.id);
        self.status.list(&nodes, |id| {
            if id == self.id {
                self.node_id().to_string()
            } else {
                self.node_id_of(id)
            }
        })
    }

    /// Never ends. If a refresh takes longer than the interval, the next one is delayed.
    pub(crate) async fn refresh_status(&self, every: Duration) {
        let mut interval = interval(every);
        interval.set_missed_tick_behavior(MissedTickBehavior::Delay);
        loop {
            interval.tick().await;
            tokio::join!(self.status.check_own(), self.ask_for_status());
        }
    }

    fn member_ids(&self) -> BTreeSet<RaftId> {
        let membership = self.metrics().membership_config;
        membership.nodes().map(|(id, _)| *id).collect()
    }

    async fn ask_for_status(&self) {
        let members = self.member_ids();
        let others = members.iter().filter(|id| **id != self.id);
        let (connected, not_connected): (Vec<RaftId>, Vec<RaftId>) =
            others.partition(|id| self.is_connected(**id));
        let ask_all = connected.into_iter().map(|id| {
            let mut nodes = vec![id];
            nodes.extend(&not_connected);
            async move { (id, self.ask_peer_for_status(id, nodes).await) }
        });
        let answers = join_all(ask_all).await.into_iter().collect();
        self.status.update(&members, &answers);
    }

    async fn ask_peer_for_status(
        &self,
        id: RaftId,
        nodes: Vec<RaftId>,
    ) -> Result<Vec<StatusEntry>, String> {
        let peer = self.peers.get(id).ok_or("not connected")?;
        match timeout(STATUS_TIMEOUT, peer.request(Request::Status { nodes })).await {
            Ok(Ok(Response::Status(answer))) => Ok(answer),
            Ok(Ok(_)) => Err("unexpected response".to_string()),
            Ok(Err(error)) => Err(error.to_string()),
            Err(_) => Err(format!(
                "no response within {} seconds",
                STATUS_TIMEOUT.as_secs()
            )),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn service() -> StatusService {
        StatusService::new(1, NodeHealth::default())
    }

    fn status(id: RaftId, age_ms: u64, error: Option<&str>) -> StatusEntry {
        StatusEntry {
            id,
            report: HealthReport {
                status: HealthStatus::Healthy,
                modules: BTreeMap::new(),
            },
            age_ms,
            error: error.map(str::to_string),
        }
    }

    fn list(service: &StatusService, members: &[RaftId]) -> Vec<NodeStatus> {
        service.list(&members.iter().copied().collect(), |id| id.to_string())
    }

    #[test]
    fn uses_the_newest_report_of_others_and_adds_the_ages() {
        let service = service();
        let answers = Answers::from([
            (
                2,
                Ok(vec![status(2, 0, None), status(4, 9_000, Some("lost"))]),
            ),
            (3, Ok(vec![status(3, 0, None), status(4, 5_000, None)])),
        ]);
        service.update(&BTreeSet::from([1, 2, 3, 4]), &answers);
        let nodes = list(&service, &[2, 3, 4]);
        assert_eq!((&nodes[0].via, nodes[0].age_seconds), (&None, Some(0)));
        assert_eq!(nodes[2].via.as_deref(), Some("3"));
        assert_eq!((nodes[2].age_seconds, &nodes[2].error), (Some(5), &None));

        // An older one does not replace it, but tells that there is a problem.
        let answers = Answers::from([(2, Ok(vec![status(4, 60_000, Some("lost"))]))]);
        service.update(&BTreeSet::from([1, 2, 3, 4]), &answers);
        let nodes = list(&service, &[4]);
        assert_eq!(nodes[0].age_seconds, Some(5));
        assert_eq!(nodes[0].error.as_deref(), Some("lost"));
    }

    #[test]
    fn passes_on_only_what_it_got_directly() {
        let service = service();
        let answers = Answers::from([(2, Ok(vec![status(2, 7_000, None), status(3, 0, None)]))]);
        service.update(&BTreeSet::from([1, 2, 3]), &answers);
        let answer = service.answer(&[2, 3, 4]);
        assert_eq!(answer.iter().map(|s| s.id).collect::<Vec<_>>(), [2]);
        assert!(answer[0].age_ms >= 7_000);
    }

    #[test]
    fn keeps_the_last_report_of_members_only() {
        let service = service();
        let members = BTreeSet::from([1, 2, 3]);
        let answers = Answers::from([(2, Ok(vec![status(2, 0, None)])), (3, Ok(vec![]))]);
        service.update(&members, &answers);
        service.update(&members, &Answers::from([(2, Err("broken".to_string()))]));
        let nodes = list(&service, &[2, 3]);
        assert!(nodes[0].status.is_some());
        assert_eq!(nodes[0].error.as_deref(), Some("broken"));
        assert!(nodes[1].status.is_none());
        assert_eq!(nodes[1].error.as_deref(), Some("not connected"));

        service.update(&BTreeSet::from([1, 3]), &Answers::new());
        assert!(service.answer(&[2]).is_empty());
    }
}
