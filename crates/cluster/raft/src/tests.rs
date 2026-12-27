//! Runs clusters of several nodes in a single process.

use std::path::Path;
use std::sync::Arc;
use std::time::Duration;

use blcks_core::registry::NodeHealth;
use blcks_encryption::envelope::StorageKey;
use blcks_encryption::secret::Secret;
use blcks_module::HealthStatus;
use openraft::storage::RaftStateMachine;
use tempfile::TempDir;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpSocket, TcpStream};
use tokio::time::{sleep, timeout};
use uuid::Uuid;

use super::membership::DuplicateNodeId;
use super::{Node, NodeStatus, WriteError};
use crate::health::{Reachability, check_network};
use crate::key_value::state::{self, Command};
use crate::model::{Member, PeerAddress};
use crate::network::transport::{self, PreSharedKey};
use crate::network::{Request, Response};
use crate::payload::Payload;
use crate::storage::Storage;

thread_local! {
    /// Different for each test, because all of them run at the same time. A node could get the port of
    /// a stopped one from another test, and would join the wrong cluster.
    static SECRET: String = format!("{}{}", Uuid::new_v4().simple(), Uuid::new_v4().simple());
}
const OTHER_SECRET: &str = "60303ae22b998861bce3b28f33eec1be758a213c86c93c076dbe9f558c11c752";

const STATUS_INTERVAL: Duration = Duration::from_millis(200);

/// Every node gets its own runtime, so that dropping it stops the node like a crash would.
struct TestNode {
    node: Arc<Node>,
    address: PeerAddress,
    joined: tokio::task::JoinHandle<Result<(), DuplicateNodeId>>,
    runtime: Option<tokio::runtime::Runtime>,
}

impl Drop for TestNode {
    fn drop(&mut self) {
        self.runtime.take().unwrap().shutdown_background();
    }
}

struct Options<'a> {
    /// Defaults to a unique ID
    node_id: Option<&'a str>,
    /// Defaults to the one of the test
    secret: Option<&'a str>,
    port: u16,
    reachable: bool,
    /// Listed for the other nodes instead of the real one.
    advertised: Option<&'a str>,
    peers: &'a [&'a PeerAddress],
}

const DEFAULTS: Options = Options {
    node_id: None,
    secret: None,
    port: 0,
    reachable: true,
    advertised: None,
    peers: &[],
};

async fn start(directory: &Path, options: Options<'_>) -> TestNode {
    let runtime = tokio::runtime::Runtime::new().unwrap();
    let secret = options
        .secret
        .map_or_else(|| SECRET.with(String::clone), str::to_string);
    let secret = Secret::new(secret).unwrap();
    let key = PreSharedKey::derive(&secret);
    let storage_key = StorageKey::derive(&secret);
    let path = directory.join("a.db");
    let peers: Vec<PeerAddress> = options.peers.iter().map(|p| (*p).clone()).collect();
    let (port, reachable) = (options.port, options.reachable);
    let advertised = options.advertised.map(|address| address.parse().unwrap());
    let node_id = options
        .node_id
        .map_or_else(|| Uuid::new_v4().to_string(), str::to_string);
    let (node, address, joined) = runtime
        .spawn(async move {
            let listener = TcpListener::bind(("127.0.0.1", port)).await.unwrap();
            let address: PeerAddress = listener.local_addr().unwrap().to_string().parse().unwrap();
            // The database stays locked until a stopped node is gone completely.
            let mut storage = Storage::open(&path, std::slice::from_ref(&storage_key));
            for _ in 0..50 {
                if storage.is_ok() {
                    break;
                }
                sleep(Duration::from_millis(100)).await;
                storage = Storage::open(&path, std::slice::from_ref(&storage_key));
            }
            let member = Member {
                node_id,
                address: reachable.then(|| advertised.unwrap_or_else(|| address.clone())),
            };
            let bootstrap = peers.is_empty();
            let health = NodeHealth::default();
            let node = Node::start(storage.unwrap(), key, member, bootstrap, health)
                .await
                .unwrap();
            let refreshing = node.clone();
            tokio::spawn(async move { refreshing.refresh_status(STATUS_INTERVAL).await });
            let accepting = node.clone();
            tokio::spawn(async move { accepting.accept_connections(&listener).await });
            for peer in peers {
                node.keep_connected(peer);
            }
            let joined = tokio::spawn(node.clone().join_cluster());
            (node, address, joined)
        })
        .await
        .unwrap();
    TestNode {
        node,
        address,
        joined,
        runtime: Some(runtime),
    }
}

/// Sets the value of a key.
fn change(key: &str, value: &str) -> Payload {
    let (key, value) = (key.to_string(), value.to_string());
    Payload::new(&Command::Set { key, value }).unwrap()
}

async fn get(node: &Node, key: &'static str) -> std::io::Result<Option<String>> {
    node.read(|connection| state::get(connection, key)).await
}

async fn eventually(what: &str, condition: impl AsyncFn() -> bool) {
    for _ in 0..200 {
        if condition().await {
            return;
        }
        sleep(Duration::from_millis(100)).await;
    }
    panic!("timed out waiting until {what}");
}

fn voters(node: &TestNode) -> usize {
    node.node.metrics().membership_config.voter_ids().count()
}

async fn write(node: &TestNode, key: &str, value: &str) {
    let change = change(key, value);
    eventually("a write succeeds", async || {
        node.node.write(change.clone()).await.is_ok()
    })
    .await;
}

async fn wait_for(node: &TestNode, key: &'static str, value: &str) {
    eventually("data is replicated", async || {
        let current = get(&node.node, key).await.unwrap();
        current.as_deref() == Some(value)
    })
    .await;
}

#[tokio::test]
async fn survives_the_loss_of_the_leader() {
    let dirs = [(); 3].map(|()| TempDir::new().unwrap());
    let first = start(dirs[0].path(), DEFAULTS).await;
    let peers = &[&first.address];
    let second = start(dirs[1].path(), Options { peers, ..DEFAULTS }).await;
    // Only knows the second node, and has to find the leader through it.
    let peers = &[&second.address];
    let third = start(dirs[2].path(), Options { peers, ..DEFAULTS }).await;
    eventually("all nodes can vote", async || {
        [&first, &second, &third].iter().all(|n| voters(n) == 3)
    })
    .await;

    write(&third, "a", "1").await;
    for node in [&first, &second, &third] {
        wait_for(node, "a", "1").await;
    }

    let port = first.address.as_str().rsplit_once(':').unwrap().1;
    let port = port.parse().unwrap();
    let first_id = first.node.id;
    drop(first);
    write(&second, "a", "2").await;
    wait_for(&third, "a", "2").await;

    // Comes back with its old identity, and catches up.
    let first = start(dirs[0].path(), Options { port, ..DEFAULTS }).await;
    assert_eq!(first.node.id, first_id);
    wait_for(&first, "a", "2").await;
    assert_eq!(voters(&first), 3);
}

#[tokio::test]
async fn unreachable_nodes_receive_data_but_do_not_vote() {
    let dirs = [(); 2].map(|()| TempDir::new().unwrap());
    let first = start(dirs[0].path(), DEFAULTS).await;
    let options = Options {
        peers: &[&first.address],
        reachable: false,
        ..DEFAULTS
    };
    let second = start(dirs[1].path(), options).await;

    // Forwarded to the leader, over the connection the second node opened.
    write(&second, "a", "1").await;
    wait_for(&first, "a", "1").await;
    wait_for(&second, "a", "1").await;
    assert_eq!(voters(&first), 1);

    drop(second);
    write(&first, "a", "2").await;
}

#[tokio::test]
async fn catches_up_from_a_snapshot() {
    let dirs = [(); 2].map(|()| TempDir::new().unwrap());
    let first = start(dirs[0].path(), DEFAULTS).await;
    // Larger than a single frame of the transport.
    let value = "x".repeat(100_000);
    write(&first, "a", &value).await;
    // Not taken from the metrics, because they are updated after the write was confirmed.
    let (last_applied, _) = first.node.storage.clone().applied_state().await.unwrap();
    let index = last_applied.unwrap().index();
    first.node.raft.trigger().snapshot().await.unwrap();
    eventually("there is a snapshot", async || {
        first.node.metrics().snapshot.is_some()
    })
    .await;
    first.node.raft.trigger().purge_log(index).await.unwrap();
    eventually("the log is purged", async || {
        first.node.metrics().purged.is_some()
    })
    .await;

    let peers = &[&first.address];
    let second = start(dirs[1].path(), Options { peers, ..DEFAULTS }).await;
    wait_for(&second, "a", &value).await;
    eventually("the snapshot is listed", async || {
        second.node.metrics().snapshot.is_some()
    })
    .await;
}

#[tokio::test]
async fn nodes_with_a_different_secret_can_not_join() {
    let dirs = [(); 2].map(|()| TempDir::new().unwrap());
    let first = start(dirs[0].path(), DEFAULTS).await;
    let options = Options {
        peers: &[&first.address],
        secret: Some(OTHER_SECRET),
        ..DEFAULTS
    };
    let second = start(dirs[1].path(), options).await;
    sleep(Duration::from_secs(2)).await;
    assert!(first.node.peers.all().is_empty());
    assert!(second.node.peers.all().is_empty());
    assert_eq!(first.node.metrics().membership_config.nodes().count(), 1);
}

#[tokio::test]
async fn node_ids_are_unique() {
    let dirs = [(); 3].map(|()| TempDir::new().unwrap());
    let options = |node_id, peers| Options {
        node_id: Some(node_id),
        peers,
        ..DEFAULTS
    };
    let first = start(dirs[0].path(), options("a", &[])).await;
    let peers = &[&first.address];

    // Both ask at the same time, only one of them can get the ID.
    let (mut second, mut third) = tokio::join!(
        start(dirs[1].path(), options("b", peers)),
        start(dirs[2].path(), options("b", peers)),
    );
    let limit = Duration::from_secs(20);
    let results = [
        timeout(limit, &mut second.joined).await.unwrap().unwrap(),
        timeout(limit, &mut third.joined).await.unwrap().unwrap(),
    ];
    assert_eq!(results.iter().filter(|r| r.is_ok()).count(), 1);
    assert_eq!(first.node.metrics().membership_config.nodes().count(), 2);

    // The rejected node can join with another ID, its data is still usable.
    let (rejected, directory) = match results[0] {
        Ok(()) => (third, dirs[2].path()),
        Err(_) => (second, dirs[1].path()),
    };
    drop(rejected);
    let mut renamed = start(directory, options("c", peers)).await;
    let result = timeout(limit, &mut renamed.joined).await.unwrap().unwrap();
    assert!(result.is_ok());

    // Members can change their ID as well, but not to one that is in use.
    drop(renamed);
    let mut conflicting = start(directory, options("a", peers)).await;
    let result = timeout(limit, &mut conflicting.joined).await.unwrap();
    assert!(result.unwrap().is_err());
}

#[tokio::test]
async fn only_accepts_nodes_with_a_common_version() {
    let directory = TempDir::new().unwrap();
    let first = start(directory.path(), DEFAULTS).await;
    let key = PreSharedKey::derive(&Secret::new(SECRET.with(String::clone)).unwrap());
    for (versions, accepted) in [
        (r#""versions":{"min":1,"max":2},"#, true),
        (r#""versions":{"min":2,"max":3},"#, false),
        // A node from before there were versions.
        ("", false),
    ] {
        let stream = TcpStream::connect(first.address.as_str()).await.unwrap();
        let (mut reader, mut writer) = transport::initiate(stream, &key).await.unwrap();
        let hello = format!(r#"{{{versions}"raft_id":7,"node_id":"other","cluster_id":null}}"#);
        writer.send(hello.as_bytes()).await.unwrap();
        // It always tells its own versions, so that the other node can explain the problem too.
        let answer = reader.receive().await.unwrap();
        assert!(answer.starts_with(br#"{"versions":{"min":1,"max":1},"#));
        let next = timeout(Duration::from_secs(5), reader.receive()).await;
        assert_eq!(matches!(next, Ok(Ok(_))), accepted, "{hello}");
    }
}

#[tokio::test]
async fn does_not_connect_to_a_different_cluster() {
    let dirs = [(); 2].map(|()| TempDir::new().unwrap());
    let first = start(dirs[0].path(), DEFAULTS).await;
    let second = start(dirs[1].path(), DEFAULTS).await;
    second.node.keep_connected(first.address.clone());
    sleep(Duration::from_secs(1)).await;
    assert!(second.node.peers.all().is_empty());
}

async fn joined(node: &mut TestNode) {
    let joined = timeout(Duration::from_secs(20), &mut node.joined).await;
    joined.expect("it did not join").unwrap().unwrap();
}

#[tokio::test]
async fn ends_if_the_storage_fails() {
    let directory = TempDir::new().unwrap();
    let first = start(directory.path(), DEFAULTS).await;
    write(&first, "a", "1").await;
    let listener = TcpListener::bind(("127.0.0.1", 0)).await.unwrap();
    assert_eq!(
        check_network(&first.node).await.status,
        HealthStatus::Healthy
    );

    first.node.storage.execute("DROP TABLE log;").await;
    let change = change("a", "");
    assert!(first.node.write(change).await.is_err());
    let ended = timeout(Duration::from_secs(10), first.node.run(&listener)).await;
    let error = ended.expect("it did not end").unwrap_err().to_string();
    assert!(error.contains("Raft has stopped"), "{error}");
    let health = check_network(&first.node).await;
    assert_eq!(health.status, HealthStatus::Unavailable);
    let node = &health.nodes[0];
    assert_eq!(node.reachability, Reachability::Local);
    let error = node.error.as_ref().unwrap();
    assert!(error.contains("Raft has stopped"), "{error}");
}

#[tokio::test]
async fn members_know_the_id_of_the_cluster() {
    let dirs = [(); 2].map(|()| TempDir::new().unwrap());
    let first = start(dirs[0].path(), DEFAULTS).await;
    write(&first, "a", "1").await;
    let cluster_id = first.node.storage.cluster_id().await.unwrap().unwrap();
    let ask = |cluster_id| {
        first.node.handle(Request::Join {
            id: 1,
            cluster_id,
            member: Member {
                node_id: "b".to_string(),
                address: None,
            },
        })
    };
    // Not added before it has stored the ID.
    assert!(matches!(ask(None).await, Response::ClusterId(id) if id == cluster_id));
    let response = ask(Some(Uuid::new_v4())).await;
    assert!(matches!(response, Response::Error(error) if error.contains("different cluster")));
    assert_eq!(first.node.metrics().membership_config.nodes().count(), 1);

    let peers = &[&first.address];
    let mut second = start(dirs[1].path(), Options { peers, ..DEFAULTS }).await;
    joined(&mut second).await;
    let known = second.node.storage.cluster_id().await.unwrap();
    assert_eq!(known, Some(cluster_id));
}

#[tokio::test]
async fn nodes_without_an_address_lose_their_vote() {
    let dirs = [(); 2].map(|()| TempDir::new().unwrap());
    let first = start(dirs[0].path(), DEFAULTS).await;
    let peers = &[&first.address];
    let options = |reachable| Options {
        node_id: Some("b"),
        peers,
        reachable,
        ..DEFAULTS
    };
    let mut second = start(dirs[1].path(), options(true)).await;
    joined(&mut second).await;
    eventually("it can vote", async || voters(&first) == 2).await;
    drop(second);

    let mut second = start(dirs[1].path(), options(false)).await;
    joined(&mut second).await;
    eventually("it can not vote", async || voters(&first) == 1).await;
    assert_eq!(first.node.metrics().membership_config.nodes().count(), 2);
    write(&first, "a", "1").await;
    wait_for(&second, "a", "1").await;
    drop(second);

    let mut second = start(dirs[1].path(), options(true)).await;
    joined(&mut second).await;
    eventually("it can vote again", async || voters(&first) == 2).await;
}

#[tokio::test]
async fn the_only_voter_keeps_its_vote_without_an_address() {
    let directory = TempDir::new().unwrap();
    let options = |reachable| Options {
        node_id: Some("a"),
        reachable,
        ..DEFAULTS
    };
    let mut first = start(directory.path(), options(true)).await;
    joined(&mut first).await;
    drop(first);
    let mut first = start(directory.path(), options(false)).await;
    joined(&mut first).await;
    write(&first, "a", "1").await;
    assert_eq!(voters(&first), 1);
}

#[tokio::test]
async fn only_the_leader_accepts_changes() {
    let dirs = [(); 2].map(|()| TempDir::new().unwrap());
    let first = start(dirs[0].path(), DEFAULTS).await;
    let options = Options {
        peers: &[&first.address],
        reachable: false,
        ..DEFAULTS
    };
    let mut second = start(dirs[1].path(), options).await;
    joined(&mut second).await;
    // Like a leader that lost its role while the change was on its way.
    let change = change("a", "");
    let response = second.node.handle(Request::Write(change.clone())).await;
    assert!(matches!(response, Response::NoLeader));

    drop(first);
    eventually("there is no leader", async || {
        matches!(
            second.node.write(change.clone()).await,
            Err(WriteError::NoLeader)
        )
    })
    .await;
}

#[tokio::test]
async fn forgets_old_addresses_of_members() {
    let dirs = [(); 2].map(|()| TempDir::new().unwrap());
    let first = start(dirs[0].path(), DEFAULTS).await;
    let peers = &[&first.address];
    let options = |advertised| Options {
        node_id: Some("b"),
        peers,
        advertised,
        ..DEFAULTS
    };
    let dials = |address: &PeerAddress| first.node.dialed.lock().unwrap().contains_key(address);
    let mut second = start(dirs[1].path(), options(Some("127.0.0.1:1"))).await;
    joined(&mut second).await;
    // Nothing listens there. The port of a stopped node could be used by another test.
    let old = "127.0.0.1:1".parse().unwrap();
    eventually("the address is used", async || dials(&old)).await;
    drop(second);

    let mut second = start(dirs[1].path(), options(None)).await;
    joined(&mut second).await;
    eventually("the new address is used", async || dials(&second.address)).await;
    eventually("the old one is not", async || !dials(&old)).await;

    // Addresses that were configured are always kept, also if they were already used before.
    first.node.keep_connected(second.address.clone());
    assert!(first.node.dialed.lock().unwrap()[&second.address]);
}

#[tokio::test]
async fn unauthenticated_connections_do_not_block_others_forever() {
    let dirs = [(); 2].map(|()| TempDir::new().unwrap());
    let first = start(dirs[0].path(), DEFAULTS).await;
    let mut silent = Vec::new();
    for _ in 0..300 {
        silent.push(TcpStream::connect(first.address.as_str()).await.unwrap());
    }
    let peers = &[&first.address];
    let second = start(dirs[1].path(), Options { peers, ..DEFAULTS }).await;
    write(&first, "a", "1").await;
    wait_for(&second, "a", "1").await;
}

#[tokio::test]
async fn unauthenticated_connections_do_not_block_other_addresses() {
    let dirs = [(); 2].map(|()| TempDir::new().unwrap());
    let first = start(dirs[0].path(), DEFAULTS).await;
    let mut silent = Vec::new();
    for _ in 0..300 {
        let socket = TcpSocket::new_v4().unwrap();
        socket.bind("127.0.0.2:0".parse().unwrap()).unwrap();
        let address = first.address.as_str().parse().unwrap();
        silent.push(socket.connect(address).await.unwrap());
    }
    // Closed at once, unlike those that are within the limit.
    let mut last = silent.pop().unwrap();
    let closed = timeout(Duration::from_secs(2), last.read(&mut [0])).await;
    assert!(matches!(closed, Ok(Ok(0) | Err(_))), "{closed:?}");
    let open = timeout(Duration::from_millis(100), silent[0].read(&mut [0])).await;
    assert!(open.is_err(), "{open:?}");

    let peers = &[&first.address];
    let mut second = start(dirs[1].path(), Options { peers, ..DEFAULTS }).await;
    // Less than it takes until the others are closed.
    let joined = timeout(Duration::from_secs(5), &mut second.joined).await;
    joined.expect("it was blocked").unwrap().unwrap();
}

/// Forwards connections, but only sends about 10 Mbit/s back.
async fn slow_link(target: PeerAddress) -> PeerAddress {
    let listener = TcpListener::bind(("127.0.0.1", 0)).await.unwrap();
    let address = listener.local_addr().unwrap().to_string().parse().unwrap();
    tokio::spawn(async move {
        while let Ok((client, _)) = listener.accept().await {
            let Ok(server) = TcpStream::connect(target.as_str()).await else {
                continue;
            };
            let (mut from_client, mut to_client) = client.into_split();
            let (mut from_server, mut to_server) = server.into_split();
            tokio::spawn(async move {
                let _ = tokio::io::copy(&mut from_client, &mut to_server).await;
            });
            tokio::spawn(async move {
                let mut buffer = vec![0; 32 * 1024];
                while let Ok(length @ 1..) = from_server.read(&mut buffer).await {
                    if to_client.write_all(&buffer[..length]).await.is_err() {
                        break;
                    }
                    sleep(Duration::from_secs_f64(length as f64 / 1_250_000.0)).await;
                }
            });
        }
    });
    address
}

#[tokio::test]
async fn slow_nodes_only_vote_once_they_have_all_data() {
    let dirs = [(); 2].map(|()| TempDir::new().unwrap());
    // Without an address, so that the second node only uses the slow link.
    let options = Options {
        reachable: false,
        ..DEFAULTS
    };
    let first = start(dirs[0].path(), options).await;
    // Each one needs longer than the time between two heartbeats.
    let value = "x".repeat(1_500_000);
    for key in ["a", "b", "c"] {
        write(&first, key, &value).await;
    }
    let link = slow_link(first.address.clone()).await;
    let options = Options {
        peers: &[&link],
        // Nothing listens there, so that the first node can not avoid the slow link either.
        advertised: Some("127.0.0.1:1"),
        ..DEFAULTS
    };
    let second = start(dirs[1].path(), options).await;

    eventually("it can vote", async || {
        // Changes are possible all the time.
        let change = change("none", "");
        first.node.write(change).await.unwrap();
        voters(&first) == 2
    })
    .await;
    // The metrics show the new voter only after it got everything from before.
    let current = get(&second.node, "c").await.unwrap();
    assert!(current == Some(value), "it can vote without all data");
}

fn status_of(node: &TestNode, other: &str) -> Option<NodeStatus> {
    let nodes = node.node.cluster_health();
    nodes.into_iter().find(|status| status.id == other)
}

#[tokio::test]
async fn all_nodes_know_the_health_of_all_others() {
    let dirs = [(); 3].map(|()| TempDir::new().unwrap());
    let options = |node_id, peers, reachable| Options {
        node_id: Some(node_id),
        peers,
        reachable,
        ..DEFAULTS
    };
    let first = start(dirs[0].path(), options("a", &[], true)).await;
    let peers = &[&first.address];
    // These two can not connect to each other.
    let second = start(dirs[1].path(), options("b", peers, false)).await;
    let third = start(dirs[2].path(), options("c", peers, false)).await;

    let knows = |node: &TestNode, other: &str, via: Option<&str>| {
        status_of(node, other).is_some_and(|status| {
            status.status.is_some() && status.error.is_none() && status.via.as_deref() == via
        })
    };
    eventually("all nodes know each other", async || {
        ["a", "b", "c"].iter().all(|id| knows(&first, id, None))
            && knows(&second, "a", None)
            && knows(&second, "b", None)
            && knows(&second, "c", Some("a"))
            && knows(&third, "b", Some("a"))
    })
    .await;

    drop(third);
    eventually("the second node knows that the third is gone", async || {
        status_of(&second, "c").unwrap().error.is_some()
    })
    .await;
    assert!(status_of(&second, "c").unwrap().status.is_some());

    // Without the only voter, there is no majority.
    drop(first);
    eventually("the last report gets old", async || {
        let status = status_of(&second, "a").unwrap();
        status.status.is_some() && status.error.is_some() && status.age_seconds >= Some(2)
    })
    .await;
    let own = status_of(&second, "b").unwrap();
    assert!(own.error.is_none() && own.age_seconds < Some(2));
}
