//! All nodes get the same data.

use super::*;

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
async fn tells_why_the_leader_did_not_accept_a_change() {
    let dirs = [(); 2].map(|()| TempDir::new().unwrap());
    let first = start(dirs[0].path(), DEFAULTS).await;
    let options = Options {
        peers: &[&first.address],
        reachable: false,
        ..DEFAULTS
    };
    let mut second = start(dirs[1].path(), options).await;
    joined(&mut second).await;
    write(&second, "a", "1").await;
    // Like a change of a newer version, that the leader does not know.
    let unknown = Payload::new(&"unknown").unwrap();
    let error = second.node.write(unknown).await.unwrap_err();
    assert!(
        matches!(&error, WriteError::Failed(text) if text == "unknown change"),
        "{error}"
    );
    write(&second, "a", "2").await;
    wait_for(&first, "a", "2").await;
}
