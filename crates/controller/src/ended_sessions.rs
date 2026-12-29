//! Which sessions ended before they expire, for all nodes and also after a restart.

use async_trait::async_trait;
use blcks_module::{BoxError, ModuleId, ModuleType};
use blcks_module_cluster::{ModuleEntriesStore, RaftClusterModule};
use blcks_module_session_authority::{EndedSessions, SESSION_DURATION, Session};
use blcks_raft::WriteError;

/// The name of the list (DATA-5).
const ENDED_SESSIONS: &str = "ended-sessions";

/// Each entry has the id of a session as its name, and the time when it expires as its value.
pub(crate) struct ReplicatedEndedSessions(ModuleEntriesStore);

impl ReplicatedEndedSessions {
    /// Of one login module.
    pub(crate) fn new(cluster: &RaftClusterModule, login: ModuleType) -> Self {
        Self(cluster.entries_of(login, ModuleId::DEFAULT, ENDED_SESSIONS))
    }

    /// Nobody accepts these anymore, also if the clocks of the nodes are different.
    async fn forget_expired(&self, now: u64) -> Result<(), BoxError> {
        for (id, expires_at) in self.0.list().await? {
            let expires_at: u64 = expires_at.parse().unwrap_or(0);
            if expires_at + SESSION_DURATION.as_secs() < now {
                self.0.delete(&id).await?;
            }
        }
        Ok(())
    }
}

#[async_trait]
impl EndedSessions for ReplicatedEndedSessions {
    async fn add(&self, session: &Session) -> Result<(), BoxError> {
        // Only the one of an app, which can not be ended alone (SESSION-1).
        let Some(expires_at) = session.expires_at else {
            return Err("a session that does not expire can not be remembered".into());
        };
        match self.0.add(&session.id, expires_at.to_string()).await {
            // It already ended.
            Ok(()) | Err(WriteError::Changed) => {}
            Err(error) => return Err(error.into()),
        }
        // This session is new, so it tells what time it is.
        let now = expires_at.saturating_sub(SESSION_DURATION.as_secs());
        if let Err(error) = self.forget_expired(now).await {
            eprintln!("could not forget expired sessions: {error}");
        }
        Ok(())
    }

    async fn contains(&self, session: &Session) -> Result<bool, BoxError> {
        Ok(self.0.get(&session.id).await?.is_some())
    }
}

#[cfg(test)]
mod tests {
    use std::sync::Arc;
    use std::time::Duration;

    use blcks_core::NodeHealth;
    use blcks_encryption::Secret;
    use blcks_encryption::envelope::StorageKey;
    use blcks_module::ControllerDataDirectory;
    use blcks_module_cluster::storage;
    use blcks_module_session_authority::SessionAuthority;
    use blcks_raft::{KeyValueStore, Member, Node, PreSharedKey};
    use tempfile::TempDir;
    use tokio::net::TcpListener;
    use tokio::time::sleep;

    use super::*;

    const LOGIN: ModuleType = ModuleType::new("email");

    #[tokio::test]
    async fn data_5_each_ended_session_is_an_own_entry_until_it_has_expired() {
        let directory = TempDir::new().unwrap();
        let secret = Secret::new("0123456789abcdef".repeat(2)).unwrap();
        let data = ControllerDataDirectory::new(directory.path());
        let storage = storage::open(&data, &StorageKey::derive(&secret)).unwrap();
        let member = Member {
            node_id: "node".to_string(),
            address: None,
        };
        let key = PreSharedKey::derive(&secret);
        let node: Arc<Node> = Node::start(storage, key, member, true, NodeHealth::default())
            .await
            .unwrap();
        let pairs = KeyValueStore::new(node.clone());
        let entry = |id: &str| format!("modules/email/default/ended-sessions/{id}");
        let mut attempts = 0;
        // There is no leader at first.
        while let Err(error) = pairs.set(entry("s0"), "1000".to_string()).await {
            attempts += 1;
            assert!(attempts < 100, "{error}");
            sleep(Duration::from_millis(100)).await;
        }
        let listener = TcpListener::bind(("127.0.0.1", 0)).await.unwrap();
        let ended = ReplicatedEndedSessions::new(&RaftClusterModule { node, listener }, LOGIN);

        let authority = SessionAuthority::derive(&secret);
        let start = || {
            let token = authority.start(LOGIN, "ada".to_string(), None);
            authority.read(LOGIN, token.value.as_bytes()).unwrap()
        };
        let [first, second, third] = [start(), start(), start()];
        for _ in 0..2 {
            ended.add(&first).await.unwrap();
        }
        ended.add(&second).await.unwrap();
        for (session, expected) in [(&first, true), (&second, true), (&third, false)] {
            assert_eq!(ended.contains(session).await.unwrap(), expected);
        }
        let stored = pairs.get(entry(&first.id)).await.unwrap();
        assert_eq!(stored, Some(first.expires_at.unwrap().to_string()));
        // It expired long ago.
        assert_eq!(pairs.get(entry("s0")).await.unwrap(), None);
    }
}
