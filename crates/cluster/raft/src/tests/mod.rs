//! Runs clusters of several nodes in a single process.

mod connections;
mod health;
mod key_value;
mod membership;
mod replication;

use std::path::Path;
use std::sync::Arc;
use std::time::Duration;

use blcks_core::NodeHealth;
use blcks_encryption::Secret;
use blcks_encryption::envelope::StorageKey;
use blcks_module::HealthStatus;
use openraft::storage::RaftStateMachine;
use tempfile::TempDir;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpSocket, TcpStream};
use tokio::time::{sleep, timeout};
use uuid::Uuid;

use crate::health::model::Reachability;
use crate::health::{NodeStatus, check_network};
use crate::key_value::model::Command;
use crate::key_value::state;
use crate::key_value::{KeyValueStore, Payload};
use crate::model::{Member, PeerAddress};
use crate::network::transport::{self, PreSharedKey};
use crate::network::{Request, Response};
use crate::node::{DuplicateNodeId, Node, WriteError};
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

async fn joined(node: &mut TestNode) {
    let joined = timeout(Duration::from_secs(20), &mut node.joined).await;
    joined.expect("it did not join").unwrap().unwrap();
}
