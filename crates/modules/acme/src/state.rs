//! What all nodes know about the certificate, below the key of the module (DATA-5).

use std::io;

use async_trait::async_trait;
use blcks_base::hex;
use blcks_module::{BoxError, ModuleId, ModuleType};
use blcks_module_cluster::{ModuleEntriesStore, RaftClusterModule};
use blcks_raft::WriteError;
use serde::de::DeserializeOwned;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};

use crate::Wanted;
use crate::authority::Proofs;

/// The entries of the list `state`.
const CERTIFICATE: &str = "certificate";
const ACCOUNT: &str = "account";
const ORDER: &str = "order";

/// Let's Encrypt allows 5 failures per hour.
const FIRST_DELAY: u64 = 5 * 60;
const MAX_DELAY: u64 = 12 * 60 * 60;

/// Never shown or logged, because it has the private key.
#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
pub(crate) struct Stored {
    pub(crate) domain: String,
    pub(crate) server: String,
    /// In the PEM format, first the one of the domain.
    pub(crate) chain: String,
    pub(crate) private_key: String,
}

/// The credentials contain a private key, so they are never shown or logged.
#[derive(Clone, Serialize, Deserialize)]
pub(crate) struct Account {
    pub(crate) server: String,
    pub(crate) email: String,
    pub(crate) credentials: String,
}

/// The order that a node works on, or why the last one failed.
#[derive(Clone, Serialize, Deserialize)]
struct Order {
    node: String,
    domain: String,
    server: String,
    /// Until then, nobody else begins with one. In seconds since 1970.
    until: u64,
    /// How many failed one after the other.
    failures: u32,
    error: Option<String>,
}

pub(crate) struct State {
    entries: ModuleEntriesStore,
    /// By the hash of the token, because this is a valid name (NAMING-1).
    proofs: ModuleEntriesStore,
    /// A certificate can not be stored, as if there was no majority.
    #[cfg(test)]
    pub(crate) fails: std::sync::atomic::AtomicBool,
}

impl State {
    pub(crate) fn new(cluster: &RaftClusterModule, module_type: ModuleType) -> Self {
        Self {
            entries: cluster.entries_of(module_type, ModuleId::DEFAULT, "state"),
            proofs: cluster.entries_of(module_type, ModuleId::DEFAULT, "proofs"),
            #[cfg(test)]
            fails: std::sync::atomic::AtomicBool::default(),
        }
    }

    pub(crate) async fn certificate(&self) -> io::Result<Option<Stored>> {
        self.read(CERTIFICATE).await
    }

    pub(crate) async fn set_certificate(&self, certificate: &Stored) -> Result<(), WriteError> {
        #[cfg(test)]
        if self.fails.load(std::sync::atomic::Ordering::Relaxed) {
            return Err(WriteError::NoLeader);
        }
        self.write(CERTIFICATE, certificate).await
    }

    pub(crate) async fn account(&self) -> io::Result<Option<Account>> {
        self.read(ACCOUNT).await
    }

    pub(crate) async fn set_account(&self, account: &Account) -> Result<(), WriteError> {
        self.write(ACCOUNT, account).await
    }

    /// Why the last order for this certificate failed.
    pub(crate) async fn failure(&self, wanted: &Wanted) -> io::Result<Option<String>> {
        let order = self.read::<Order>(ORDER).await?;
        Ok(order
            .filter(|order| order.is_for(wanted))
            .and_then(|order| order.error))
    }

    /// Returns whether this node can order the certificate now. Then no other node can for `duration`.
    pub(crate) async fn reserve(
        &self,
        node: &str,
        wanted: &Wanted,
        now: u64,
        duration: u64,
    ) -> Result<bool, WriteError> {
        let new = |failures, error| Order {
            node: node.to_string(),
            domain: wanted.domain.clone(),
            server: wanted.server.clone(),
            until: now.saturating_add(duration),
            failures,
            error,
        };
        let text =
            |order: Order| serde_json::to_string(&order).expect("it only has texts and numbers");
        const RESERVED: &str = "another node was faster";
        let change = |stored: &str| {
            // What is damaged is of no use anymore.
            let stored = serde_json::from_str::<Order>(stored).ok();
            // The delay after a failure does not matter for a different domain.
            let stored = stored.filter(|stored| stored.is_for(wanted));
            match stored {
                Some(stored) if now < stored.until => Err(RESERVED.to_string()),
                Some(stored) => Ok(text(new(stored.failures, stored.error))),
                None => Ok(text(new(0, None))),
            }
        };
        match self.entries.update(ORDER, change).await {
            Ok(true) => return Ok(true),
            Ok(false) => {}
            Err(WriteError::Failed(error)) if error == RESERVED => return Ok(false),
            Err(WriteError::Changed) => return Ok(false),
            Err(error) => return Err(error),
        }
        match self.entries.add(ORDER, text(new(0, None))).await {
            Ok(()) => Ok(true),
            Err(WriteError::Changed) => Ok(false),
            Err(error) => Err(error),
        }
    }

    /// After an order that has worked. Nobody begins with the next one before `until`.
    pub(crate) async fn finish(&self, node: &str, until: u64) -> Result<(), WriteError> {
        self.change_order(node, |order| {
            order.until = until;
            order.failures = 0;
            order.error = None;
        })
        .await
    }

    /// Nobody tries it again until some time has passed, which gets longer with each failure.
    pub(crate) async fn fail(&self, node: &str, error: String, now: u64) -> Result<(), WriteError> {
        self.change_order(node, |order| {
            let delay = FIRST_DELAY.saturating_mul(1 << order.failures.min(20));
            order.until = now.saturating_add(delay.min(MAX_DELAY));
            order.failures = order.failures.saturating_add(1);
            order.error = Some(error.clone());
        })
        .await
    }

    /// Does nothing if another node has taken over.
    async fn change_order(
        &self,
        node: &str,
        change: impl Fn(&mut Order),
    ) -> Result<(), WriteError> {
        let change = |stored: &str| {
            let stored = serde_json::from_str::<Order>(stored);
            let mut order = stored.map_err(|_| "the stored order is damaged".to_string())?;
            if order.node == node {
                change(&mut order);
            }
            Ok(serde_json::to_string(&order).expect("it only has texts and numbers"))
        };
        self.entries.update(ORDER, change).await.map(drop)
    }

    pub(crate) async fn proof(&self, token: &str) -> io::Result<Option<String>> {
        self.proofs.get(&name_of(token)).await
    }

    pub(crate) async fn delete_proofs(&self) -> Result<(), BoxError> {
        for name in self.proofs.list().await?.into_keys() {
            self.proofs.delete(&name).await?;
        }
        Ok(())
    }

    /// Also `None` if it is damaged, so that it is replaced.
    async fn read<T: DeserializeOwned>(&self, name: &str) -> io::Result<Option<T>> {
        let stored = self.entries.get(name).await?;
        Ok(stored.and_then(|stored| serde_json::from_str(&stored).ok()))
    }

    async fn write(&self, name: &str, value: &impl Serialize) -> Result<(), WriteError> {
        let value = serde_json::to_string(value).expect("it only has texts");
        self.entries.set(name, value).await
    }
}

#[async_trait]
impl Proofs for State {
    async fn publish(&self, token: &str, proof: &str) -> Result<(), BoxError> {
        Ok(self.proofs.set(&name_of(token), proof.to_string()).await?)
    }
}

impl Order {
    fn is_for(&self, wanted: &Wanted) -> bool {
        self.domain == wanted.domain && self.server == wanted.server
    }
}

/// Starts with a letter (NAMING-1).
fn name_of(token: &str) -> String {
    format!("t{}", hex(&Sha256::digest(token.as_bytes())[..16]))
}
