//! Limits the connections that are not authenticated yet, so that they can not use up all files or the
//! memory, and nobody can block the connections of others without knowing the secret.

use std::collections::HashMap;
use std::net::{IpAddr, Ipv6Addr};
use std::sync::{Arc, Mutex};

use tokio::sync::{OwnedSemaphorePermit, Semaphore};

/// Of all addresses together. More connections have to wait.
const MAX: usize = 256;
/// More connections of the same address are closed. Several nodes can have the same one, if they are
/// behind a NAT.
const MAX_PER_ADDRESS: usize = 16;

/// The number of handshakes by address. Contains only addresses that have some.
type Counts = Arc<Mutex<HashMap<IpAddr, usize>>>;

pub(crate) struct Handshakes {
    all: Arc<Semaphore>,
    counts: Counts,
}

/// Space for one more handshake.
pub(crate) struct Slot {
    permit: OwnedSemaphorePermit,
    counts: Counts,
}

/// Has to be dropped once the connection is authenticated, or closed.
pub(crate) struct Handshake {
    _permit: OwnedSemaphorePermit,
    counts: Counts,
    address: IpAddr,
}

impl Handshakes {
    pub(crate) fn new() -> Self {
        Self {
            all: Arc::new(Semaphore::new(MAX)),
            counts: Counts::default(),
        }
    }

    /// Waits until there is space. Has to be called before a connection is accepted.
    pub(crate) async fn slot(&self) -> Slot {
        let permit = self.all.clone().acquire_owned().await;
        Slot {
            permit: permit.expect("the semaphore is never closed"),
            counts: self.counts.clone(),
        }
    }
}

impl Slot {
    /// `None` if the address already has too many handshakes.
    pub(crate) fn begin(self, address: IpAddr) -> Option<Handshake> {
        let address = group(address);
        let mut counts = self.counts.lock().unwrap();
        let count = counts.entry(address).or_default();
        if *count >= MAX_PER_ADDRESS {
            return None;
        }
        *count += 1;
        drop(counts);
        Some(Handshake {
            _permit: self.permit,
            counts: self.counts,
            address,
        })
    }
}

impl Drop for Handshake {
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

/// A single computer usually has a whole IPv6 network of 64 bits, so all of its addresses count as the
/// same one.
fn group(address: IpAddr) -> IpAddr {
    match address.to_canonical() {
        IpAddr::V6(address) => Ipv6Addr::from_bits(address.to_bits() >> 64 << 64).into(),
        address => address,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn limits_each_address() {
        let handshakes = Handshakes::new();
        let begin = async |address: &str| handshakes.slot().await.begin(address.parse().unwrap());
        let mut first = Vec::new();
        for _ in 0..MAX_PER_ADDRESS {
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
        assert!(handshakes.counts.lock().unwrap().is_empty());
        assert_eq!(handshakes.all.available_permits(), MAX);
    }

    #[test]
    fn addresses_of_the_same_network_count_as_one() {
        let group = |address: &str| super::group(address.parse().unwrap());
        assert_eq!(group("2001:db8::1"), group("2001:db8::ffff:0:0:1"));
        assert_ne!(group("2001:db8::1"), group("2001:db8:0:1::1"));
        assert_ne!(group("10.0.0.1"), group("10.0.0.2"));
        assert_ne!(group("::ffff:10.0.0.1"), group("::ffff:10.0.0.2"));
    }
}
