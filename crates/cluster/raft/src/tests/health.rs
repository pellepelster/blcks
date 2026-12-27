//! What nodes know about the health of others.

use super::*;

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
