//! Requests and responses between nodes, over connections that either side may have opened.

use std::collections::HashMap;
use std::net::SocketAddr;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use schemars::JsonSchema;
use serde::Serialize;
use tokio::sync::{mpsc, oneshot};
use tokio::time::interval;
use tokio::time::timeout;

use super::protocol::{Message, Request, Response};
use super::transport::{Reader, TransportError, Writer};
use crate::model::RaftId;

const HEARTBEAT_INTERVAL: Duration = Duration::from_secs(5);

#[derive(Debug, thiserror::Error)]
#[error("connection lost")]
pub(crate) struct ConnectionLost;

#[derive(Clone, Copy, Debug, PartialEq, Serialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
pub(crate) enum Direction {
    /// Opened by this node.
    Outgoing,
    /// Opened by the peer.
    Incoming,
}

#[derive(Clone)]
pub(crate) struct PeerInfo {
    pub(crate) id: RaftId,
    pub(crate) node_id: String,
    pub(crate) direction: Direction,
    /// Differs from the address of the peer if there is a NAT in between.
    pub(crate) remote_address: SocketAddr,
}

/// Sends requests to a connected node.
pub(crate) struct Peer {
    pub(crate) info: PeerInfo,
    pub(crate) connected_since: Instant,
    outgoing: mpsc::Sender<Message>,
    pending: Mutex<HashMap<u64, oneshot::Sender<Response>>>,
    next_request: AtomicU64,
}

impl Peer {
    pub(crate) async fn request(&self, request: Request) -> Result<Response, ConnectionLost> {
        let id = self.next_request.fetch_add(1, Ordering::Relaxed);
        let (sender, receiver) = oneshot::channel();
        self.pending.lock().unwrap().insert(id, sender);
        let _pending = Pending { peer: self, id };
        let message = Message::Request { id, request };
        (self.outgoing.send(message).await).map_err(|_| ConnectionLost)?;
        receiver.await.map_err(|_| ConnectionLost)
    }

    /// Returns what `accept` finds in the response, or why there is none.
    pub(crate) async fn ask<T>(
        &self,
        request: Request,
        limit: Duration,
        accept: impl FnOnce(Response) -> Option<T>,
    ) -> Result<T, String> {
        match timeout(limit, self.request(request)).await {
            Ok(Ok(response)) => accept(response).ok_or("unexpected response".to_string()),
            Ok(Err(error)) => Err(error.to_string()),
            Err(_) => Err(format!("no response within {} seconds", limit.as_secs())),
        }
    }
}

/// Forgets a request once nothing waits for its response anymore, also if it is cancelled.
struct Pending<'a> {
    peer: &'a Peer,
    id: u64,
}

impl Drop for Pending<'_> {
    fn drop(&mut self) {
        self.peer.pending.lock().unwrap().remove(&self.id);
    }
}

/// All currently connected nodes.
#[derive(Clone, Default)]
pub(crate) struct Peers(Arc<Mutex<HashMap<RaftId, Vec<Arc<Peer>>>>>);

impl Peers {
    /// Two nodes can have more than one connection, if both of them opened one.
    pub(crate) fn get(&self, id: RaftId) -> Option<Arc<Peer>> {
        self.0.lock().unwrap().get(&id)?.last().cloned()
    }

    pub(crate) fn all(&self) -> Vec<Arc<Peer>> {
        let peers = self.0.lock().unwrap();
        peers.values().filter_map(|p| p.last().cloned()).collect()
    }

    /// All connections to a node, usually one or two.
    pub(crate) fn connections(&self, id: RaftId) -> Vec<Arc<Peer>> {
        let peers = self.0.lock().unwrap();
        peers.get(&id).cloned().unwrap_or_default()
    }

    fn add(&self, peer: Arc<Peer>) {
        let mut peers = self.0.lock().unwrap();
        peers.entry(peer.info.id).or_default().push(peer);
    }

    fn remove(&self, peer: &Arc<Peer>) {
        let mut peers = self.0.lock().unwrap();
        if let Some(connections) = peers.get_mut(&peer.info.id) {
            connections.retain(|other| !Arc::ptr_eq(other, peer));
            if connections.is_empty() {
                peers.remove(&peer.info.id);
            }
        }
    }

    /// Serves a connection until it is lost, and returns the reason.
    pub(crate) async fn serve<H, F>(
        &self,
        info: PeerInfo,
        mut reader: Reader,
        mut writer: Writer,
        handle: H,
    ) -> TransportError
    where
        H: Fn(Request) -> F,
        F: Future<Output = Response> + Send + 'static,
    {
        let (outgoing, mut messages) = mpsc::channel(64);
        let peer = Arc::new(Peer {
            info,
            connected_since: Instant::now(),
            outgoing: outgoing.clone(),
            pending: Mutex::default(),
            next_request: AtomicU64::new(0),
        });
        self.add(peer.clone());

        let send = async {
            let mut heartbeat = interval(HEARTBEAT_INTERVAL);
            loop {
                let message = tokio::select! {
                    Some(message) = messages.recv() => message,
                    _ = heartbeat.tick() => Message::Heartbeat,
                };
                let bytes = serde_json::to_vec(&message).expect("messages can be serialized");
                if let Err(error) = writer.send(&bytes).await {
                    return error;
                }
            }
        };
        let receive = async {
            loop {
                let bytes = match reader.receive().await {
                    Ok(bytes) => bytes,
                    Err(error) => return error,
                };
                match serde_json::from_slice(&bytes) {
                    Ok(Message::Request { id, request }) => {
                        let response = handle(request);
                        let outgoing = outgoing.clone();
                        // Not awaited, so that slow requests do not hold up others.
                        tokio::spawn(async move {
                            let response = response.await;
                            let _ = outgoing.send(Message::Response { id, response }).await;
                        });
                    }
                    Ok(Message::Response { id, response }) => {
                        let sender = peer.pending.lock().unwrap().remove(&id);
                        if let Some(sender) = sender {
                            let _ = sender.send(response);
                        }
                    }
                    Ok(Message::Heartbeat) => {}
                    Err(error) => return std::io::Error::from(error).into(),
                }
            }
        };
        let reason = tokio::select! {
            error = send => error,
            error = receive => error,
        };

        self.remove(&peer);
        // Closed before clearing, so that no request can be left waiting for a response.
        messages.close();
        peer.pending.lock().unwrap().clear();
        reason
    }
}

#[cfg(test)]
mod tests {
    use blcks_encryption::Secret;
    use tokio::net::{TcpListener, TcpStream};
    use tokio::time::timeout;

    use super::super::transport::{PreSharedKey, initiate, respond};
    use super::*;

    #[tokio::test]
    async fn requests_end_when_the_connection_is_lost() {
        let key = PreSharedKey::derive(&Secret::new("0123456789abcdef".repeat(2)).unwrap());
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let address = listener.local_addr().unwrap();
        let (outgoing, incoming) = tokio::join!(TcpStream::connect(address), listener.accept());
        let (ours, theirs) = tokio::join!(
            initiate(outgoing.unwrap(), &key),
            respond(incoming.unwrap().0, &key)
        );
        let ((reader, writer), (mut other_reader, other_writer)) = (ours.unwrap(), theirs.unwrap());
        let info = PeerInfo {
            id: 1,
            node_id: "a".to_string(),
            direction: Direction::Outgoing,
            remote_address: address,
        };
        let peers = Peers::default();
        let serve = peers.serve(info, reader, writer, async |_| {
            unreachable!("it asks nothing")
        });
        let request = async {
            let peer = peers.get(1).expect("it is connected");
            let lose = async {
                // Never answers the request.
                loop {
                    let message = other_reader.receive().await.unwrap();
                    if let Message::Request { .. } = serde_json::from_slice(&message).unwrap() {
                        break;
                    }
                }
                drop((other_reader, other_writer));
            };
            // The peer is still held, as by others that wait for something else.
            let (answer, ()) = tokio::join!(peer.request(Request::Health), lose);
            assert!(answer.is_err());
            assert!(peer.request(Request::Health).await.is_err());
        };
        let both = async { tokio::join!(serve, request) };
        timeout(Duration::from_secs(5), both)
            .await
            .expect("the request still waits");
        assert!(peers.all().is_empty());
    }

    #[tokio::test]
    async fn forgets_cancelled_requests() {
        let (outgoing, _messages) = mpsc::channel(1);
        let peer = Peer {
            info: PeerInfo {
                id: 1,
                node_id: "a".to_string(),
                direction: Direction::Outgoing,
                remote_address: "127.0.0.1:1".parse().unwrap(),
            },
            connected_since: Instant::now(),
            outgoing,
            pending: Mutex::default(),
            next_request: AtomicU64::new(0),
        };
        // The first one is sent, there is no space for the second one.
        for _ in 0..2 {
            let request = peer.request(Request::Health);
            assert!(timeout(Duration::from_millis(10), request).await.is_err());
            assert!(peer.pending.lock().unwrap().is_empty());
        }
    }
}
