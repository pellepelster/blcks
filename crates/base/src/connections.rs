//! Limits connections, so that they can not use up all files or the memory, and nobody can block the
//! connections of others.

use std::collections::HashMap;
use std::net::IpAddr;
use std::sync::{Arc, Mutex};

use tokio::sync::{OwnedSemaphorePermit, Semaphore};

use crate::client_of;

/// The number of connections by client. Contains only clients that have some.
type Counts = Arc<Mutex<HashMap<IpAddr, usize>>>;

pub struct ConnectionLimit {
    all: Arc<Semaphore>,
    max_per_client: usize,
    counts: Counts,
}

/// Space for one more connection.
pub struct ConnectionSlot {
    permit: OwnedSemaphorePermit,
    max_per_client: usize,
    counts: Counts,
}

/// Has to be dropped once the connection is closed, or does not count anymore.
pub struct CountedConnection {
    _permit: OwnedSemaphorePermit,
    counts: Counts,
    address: IpAddr,
}

impl ConnectionLimit {
    /// More than `max` connections have to wait. More than `max_per_client` of the same client are closed. Several
    /// clients can have the same address, if they are behind a NAT.
    pub fn new(max: usize, max_per_client: usize) -> Self {
        Self {
            all: Arc::new(Semaphore::new(max)),
            max_per_client,
            counts: Counts::default(),
        }
    }

    /// Waits until there is space. Has to be called before a connection is accepted.
    pub async fn slot(&self) -> ConnectionSlot {
        let permit = self.all.clone().acquire_owned().await;
        ConnectionSlot {
            permit: permit.expect("the semaphore is never closed"),
            max_per_client: self.max_per_client,
            counts: self.counts.clone(),
        }
    }
}

impl ConnectionSlot {
    /// `None` if the client already has too many connections.
    pub fn begin(self, address: IpAddr) -> Option<CountedConnection> {
        let address = client_of(address);
        let mut counts = self.counts.lock().unwrap();
        let count = counts.entry(address).or_default();
        if *count >= self.max_per_client {
            return None;
        }
        *count += 1;
        drop(counts);
        Some(CountedConnection {
            _permit: self.permit,
            counts: self.counts,
            address,
        })
    }
}

impl Drop for CountedConnection {
    fn drop(&mut self) {
        let mut counts = self.counts.lock().unwrap();
        if let Some(count) = counts.get_mut(&self.address) {
            *count -= 1;
            if *count == 0 {
                counts.remove(&self.address);
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn limits_each_client() {
        const MAX: usize = 32;
        const MAX_PER_CLIENT: usize = 4;
        let limit = ConnectionLimit::new(MAX, MAX_PER_CLIENT);
        let begin = async |address: &str| limit.slot().await.begin(address.parse().unwrap());
        let mut first = Vec::new();
        for _ in 0..MAX_PER_CLIENT {
            first.push(begin("10.0.0.1").await.unwrap());
        }
        for _ in 0..2 * MAX {
            assert!(begin("10.0.0.1").await.is_none());
        }
        // The same address, as it is seen by a listener for IPv6.
        assert!(begin("::ffff:10.0.0.1").await.is_none());
        let other = begin("10.0.0.2").await.unwrap();

        first.pop();
        let again = begin("10.0.0.1").await.unwrap();
        assert!(begin("10.0.0.1").await.is_none());
        drop((first, other, again));
        assert!(limit.counts.lock().unwrap().is_empty());
        assert_eq!(limit.all.available_permits(), MAX);
    }
}
