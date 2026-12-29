//! Opens and accepts connections to other nodes.

use std::collections::hash_map::Entry;
use std::io;
use std::net::SocketAddr;
use std::sync::Arc;
use std::time::{Duration, Instant};

use blcks_base::ConnectionLimit;
use tokio::net::{TcpListener, TcpStream};
use tokio::time::{sleep, timeout};

use super::Node;
use crate::model::PeerAddress;
use crate::network::transport::{self, Reader, TransportError, Writer};
use crate::network::{Direction, Hello, HelloError, PeerInfo, Versions};

/// Connections that are not authenticated yet, so that nobody can block others without knowing the secret.
const MAX_HANDSHAKES: usize = 256;
const MAX_HANDSHAKES_PER_CLIENT: usize = 16;
const CONNECT_TIMEOUT: Duration = Duration::from_secs(10);
const MIN_RETRY_DELAY: Duration = Duration::from_millis(250);
/// Short enough to not delay elections much after an outage.
const MAX_RETRY_DELAY: Duration = Duration::from_secs(5);
/// For problems that do not go away by themselves, like a different secret.
const MISCONFIGURED_RETRY_DELAY: Duration = Duration::from_secs(30);
/// Before that, the peer could also have closed the connection because it had too many handshakes.
const MISCONFIGURED_AFTER: Duration = Duration::from_secs(30);

#[derive(Debug, thiserror::Error)]
enum ConnectError {
    #[error("timed out")]
    TimedOut,
    #[error("connected to itself")]
    ConnectedToSelf,
    #[error("peer belongs to a different cluster")]
    DifferentCluster,
    #[error(transparent)]
    Hello(#[from] HelloError),
    #[error(transparent)]
    Io(#[from] io::Error),
    #[error(transparent)]
    Transport(#[from] TransportError),
}

impl Node {
    pub(crate) async fn accept_connections(self: Arc<Self>, listener: &TcpListener) {
        let handshakes = ConnectionLimit::new(MAX_HANDSHAKES, MAX_HANDSHAKES_PER_CLIENT);
        loop {
            let slot = handshakes.slot().await;
            match listener.accept().await {
                Ok((stream, address)) => {
                    // Not printed, because there can be very many of them.
                    let Some(counted) = slot.begin(address.ip()) else {
                        continue;
                    };
                    let node = self.clone();
                    tokio::spawn(async move {
                        let handshake = transport::respond(stream, &node.key);
                        let greeted = node.greet(handshake, Direction::Incoming, address).await;
                        drop(counted);
                        match greeted {
                            Ok((peer, reader, writer)) => node.serve(peer, reader, writer).await,
                            Err(error) => {
                                eprintln!("rejected connection from {address}: {error}");
                            }
                        }
                    });
                }
                Err(error) => {
                    eprintln!("could not accept a connection: {error}");
                    sleep(Duration::from_secs(1)).await;
                }
            }
        }
    }

    /// Opens a connection in the background, and reopens it whenever it is lost.
    pub fn keep_connected(self: &Arc<Self>, address: PeerAddress) {
        self.dial(address, true);
    }

    /// Like `keep_connected`, but only as long as a member has this address.
    pub(crate) fn connect_to_member(self: &Arc<Self>, address: PeerAddress) {
        self.dial(address, false);
    }

    /// Forgets the address if it is not needed anymore.
    fn is_needed(&self, address: &PeerAddress) -> bool {
        let mut dialed = self.dialed.lock().unwrap();
        let needed = dialed.get(address) == Some(&true) || self.could_be_member(address);
        if !needed {
            dialed.remove(address);
        }
        needed
    }

    /// Whether a member has this address. Before this node has joined, all of them could have it.
    fn could_be_member(&self, address: &PeerAddress) -> bool {
        let membership = self.metrics().membership_config;
        let mut members = membership.nodes().map(|(_, member)| member).peekable();
        members.peek().is_none() || members.any(|m| m.address.as_ref() == Some(address))
    }

    fn dial(self: &Arc<Self>, address: PeerAddress, always: bool) {
        if self.member.address.as_ref() == Some(&address) {
            return;
        }
        match self.dialed.lock().unwrap().entry(address.clone()) {
            Entry::Vacant(entry) => entry.insert(always),
            Entry::Occupied(mut entry) => {
                *entry.get_mut() |= always;
                return;
            }
        };
        let node = self.clone();
        tokio::spawn(async move {
            let mut delay = MIN_RETRY_DELAY;
            let mut last_error = String::new();
            let mut rejected_since = None;
            loop {
                let connect = async {
                    let stream = timeout(CONNECT_TIMEOUT, TcpStream::connect(address.as_str()))
                        .await
                        .map_err(|_| ConnectError::TimedOut)??;
                    let remote_address = stream.peer_addr()?;
                    let handshake = transport::initiate(stream, &node.key);
                    node.greet(handshake, Direction::Outgoing, remote_address)
                        .await
                };
                match connect.await {
                    Ok((peer, reader, writer)) => {
                        delay = MIN_RETRY_DELAY;
                        rejected_since = None;
                        last_error.clear();
                        node.serve(peer, reader, writer).await;
                    }
                    Err(ConnectError::ConnectedToSelf) => return,
                    Err(error) => {
                        if matches!(
                            error,
                            ConnectError::DifferentCluster
                                | ConnectError::Hello(HelloError::IncompatibleVersion(_))
                                | ConnectError::Transport(TransportError::HandshakeRejected)
                        ) {
                            let since = *rejected_since.get_or_insert_with(Instant::now);
                            if since.elapsed() >= MISCONFIGURED_AFTER {
                                delay = MISCONFIGURED_RETRY_DELAY;
                            }
                        } else {
                            rejected_since = None;
                        }
                        // Peers can be offline for long, so the same error is only logged once.
                        let error = error.to_string();
                        if error != last_error {
                            eprintln!("could not connect to {address}, will keep trying: {error}");
                            last_error = error;
                        }
                    }
                }
                if !node.is_needed(&address) {
                    return;
                }
                // Randomized, so that nodes do not all reconnect at once after an outage.
                sleep(delay.mul_f64(0.5 + fastrand::f64() / 2.0)).await;
                delay = (delay * 2).min(MAX_RETRY_DELAY);
            }
        });
    }

    async fn greet(
        &self,
        handshake: impl Future<Output = Result<(Reader, Writer), TransportError>>,
        direction: Direction,
        remote_address: SocketAddr,
    ) -> Result<(PeerInfo, Reader, Writer), ConnectError> {
        let greet = async {
            let (mut reader, mut writer) = handshake.await?;
            let cluster_id = self.storage.cluster_id().await?;
            let hello = Hello {
                versions: Versions::SUPPORTED,
                raft_id: self.id,
                node_id: self.member.node_id.clone(),
                cluster_id,
            };
            let hello = serde_json::to_vec(&hello).map_err(io::Error::from)?;
            writer.send(&hello).await?;
            let peer = Hello::parse(&reader.receive().await?)?;

            if peer.raft_id == self.id {
                return Err(ConnectError::ConnectedToSelf);
            }
            if let (Some(own), Some(other)) = (cluster_id, peer.cluster_id)
                && own != other
            {
                return Err(ConnectError::DifferentCluster);
            }
            let info = PeerInfo {
                id: peer.raft_id,
                node_id: peer.node_id,
                direction,
                remote_address,
            };
            Ok((info, reader, writer))
        };
        timeout(CONNECT_TIMEOUT, greet)
            .await
            .unwrap_or(Err(ConnectError::TimedOut))
    }

    async fn serve(self: &Arc<Self>, peer: PeerInfo, reader: Reader, writer: Writer) {
        let node_id = peer.node_id.clone();
        println!("connected to node {node_id}");
        let handle = |request| {
            let node = self.clone();
            async move { node.handle(request).await }
        };
        let reason = self.peers.serve(peer, reader, writer, handle).await;
        println!("lost connection to node {node_id}: {reason}");
    }
}
