//! Who can connect to a node.

use super::*;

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
