//! Changes that several nodes make, and unusual ones.

use openraft::RaftLogReader;

use super::*;

async fn start_two(dirs: &[TempDir; 2]) -> [TestNode; 2] {
    let first = start(dirs[0].path(), DEFAULTS).await;
    let peers = &[&first.address];
    let second = start(dirs[1].path(), Options { peers, ..DEFAULTS }).await;
    eventually("both nodes can vote", async || {
        [&first, &second].iter().all(|node| voters(node) == 2)
    })
    .await;
    [first, second]
}

fn store(node: &TestNode) -> KeyValueStore {
    KeyValueStore::new(node.node.clone())
}

#[tokio::test]
async fn followers_change_values_through_the_leader() {
    let dirs = [(); 2].map(|()| TempDir::new().unwrap());
    let [first, second] = &start_two(&dirs).await;
    let key = || "a".to_string();
    let some = |value: &str| Some(value.to_string());
    let (leader, follower) = (store(first), store(second));
    follower.set(key(), "1".to_string()).await.unwrap();
    // Confirmed once the leader has applied it, while the follower can still have the old value.
    assert_eq!(leader.get(key()).await.unwrap(), some("1"));
    wait_for(second, "a", "1").await;

    let replaced = follower.replace(key(), some("1"), "2".to_string()).await;
    replaced.unwrap();
    assert_eq!(leader.get(key()).await.unwrap(), some("2"));
    for expected in [some("1"), None] {
        let replaced = follower.replace(key(), expected, "3".to_string()).await;
        assert!(matches!(replaced, Err(WriteError::Changed)));
    }
    assert_eq!(leader.get(key()).await.unwrap(), some("2"));

    follower.delete(key()).await.unwrap();
    assert_eq!(leader.get(key()).await.unwrap(), None);
    eventually("the follower deletes it too", async || {
        follower.get(key()).await.unwrap().is_none()
    })
    .await;
}

#[tokio::test]
async fn only_one_of_two_nodes_can_replace_a_value() {
    let dirs = [(); 2].map(|()| TempDir::new().unwrap());
    let nodes = start_two(&dirs).await;
    let mut expected = None;
    for round in 0..20 {
        let replace = async |name: &str, node| {
            let value = format!("{name}{round}");
            let store = store(node);
            let result = store.replace("a".to_string(), expected.clone(), value.clone());
            match result.await {
                Ok(()) => Some(value),
                Err(WriteError::Changed) => None,
                Err(error) => panic!("{error}"),
            }
        };
        let results = tokio::join!(replace("first", &nodes[0]), replace("second", &nodes[1]));
        let winner = match results {
            (Some(value), None) | (None, Some(value)) => value,
            other => panic!("{other:?}"),
        };
        let stored = store(&nodes[0]).get("a".to_string()).await.unwrap();
        assert_eq!(stored.as_deref(), Some(&*winner));
        expected = stored;
    }
}

#[tokio::test]
async fn keeps_unusual_keys_and_values_apart() {
    let directory = TempDir::new().unwrap();
    let node = start(directory.path(), DEFAULTS).await;
    write(&node, "a", "1").await;
    let store = store(&node);
    let long = "k".repeat(100_000);
    // The two forms of `ä` look the same.
    let keys = [
        "", "\0", "a\0b", "a", "A", "\u{e4}", "a\u{308}", "%", " a", &long,
    ];
    for key in keys {
        store
            .set(key.to_string(), format!("{key}\0\n"))
            .await
            .unwrap();
    }
    for key in keys {
        let value = store.get(key.to_string()).await.unwrap();
        assert_eq!(value, Some(format!("{key}\0\n")));
    }
}

/// All nodes would stop once they apply it, also after each restart.
#[tokio::test]
async fn unknown_changes_do_not_get_into_the_log() {
    let directory = TempDir::new().unwrap();
    let node = start(directory.path(), DEFAULTS).await;
    write(&node, "a", "1").await;
    let unknown = Payload::new(&"private").unwrap();
    let response = node.node.handle(Request::Write(unknown)).await;
    assert!(matches!(response, Response::Error(error) if error == "unknown change"));
    store(&node)
        .set("a".to_string(), "2".to_string())
        .await
        .unwrap();
    assert_eq!(node.node.raft_error(), None);
}

#[tokio::test]
async fn reads_only_the_entries_that_are_sent_at_once() {
    const HALF: usize = 512 * 1024;
    let directory = TempDir::new().unwrap();
    let node = start(directory.path(), DEFAULTS).await;
    write(&node, "a", "1").await;
    let mut storage = node.node.storage.clone();
    let first = node.node.metrics().last_log_index.unwrap() + 1;
    // The third one does not fit, and the fourth one is too large on its own.
    for size in [HALF / 2, HALF / 2, HALF * 3 / 2, HALF * 3, 1, 1] {
        write(&node, "a", &"x".repeat(size)).await;
    }
    let (mut next, mut counts) = (first, Vec::new());
    while next < first + 6 {
        let entries = storage.limited_get_log_entries(next, first + 6).await;
        let entries = entries.unwrap();
        assert_eq!(entries[0].log_id.index(), next);
        next += entries.len() as u64;
        counts.push(entries.len());
    }
    assert_eq!(counts, [2, 1, 1, 2]);
    // Raft needs all of them in other cases.
    let all = storage.try_get_log_entries(first..first + 6).await.unwrap();
    assert_eq!(all.len(), 6);
}
