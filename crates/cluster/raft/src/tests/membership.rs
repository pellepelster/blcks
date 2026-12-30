//! Which nodes belong to a cluster, and which of them vote.

use super::*;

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

#[tokio::test]
async fn keeps_trying_to_join_after_an_error() {
    let dirs = [(); 3].map(|()| TempDir::new().unwrap());
    let first = start(dirs[0].path(), DEFAULTS).await;
    let address = first.address.clone();
    let options = Options {
        node_id: Some("second"),
        reachable: false,
        peers: &[&address],
        ..DEFAULTS
    };
    let mut second = start(dirs[1].path(), options).await;
    joined(&mut second).await;
    // Also has the address of the other one now.
    write(&second, "a", "own").await;
    wait_for(&second, "a", "own").await;
    let port = first.address.to_string();
    let port = port.rsplit(':').next().unwrap().parse().unwrap();
    drop((first, second));

    // Its own cluster is gone, and this one does not accept it.
    let other = start(dirs[2].path(), DEFAULTS).await;
    write(&other, "a", "other").await;
    let address = other.address.clone();
    let options = Options {
        node_id: Some("second"),
        reachable: false,
        peers: &[&address],
        ..DEFAULTS
    };
    let mut second = start(dirs[1].path(), options).await;
    sleep(Duration::from_secs(2)).await;
    assert!(!second.joined.is_finished());
    assert_eq!(other.node.metrics().membership_config.nodes().count(), 1);
    assert_eq!(
        get(&second.node, "a").await.unwrap().as_deref(),
        Some("own")
    );
    drop(other);

    let options = Options { port, ..DEFAULTS };
    let _first = start(dirs[0].path(), options).await;
    joined(&mut second).await;
}
