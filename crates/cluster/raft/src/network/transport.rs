//! Encrypted and mutually authenticated connections, based only on the shared secret.
//!
//! Uses the Noise protocol with a pre-shared key and ephemeral keys on both sides. There are no
//! long-lived keys or certificates, and learning the secret later does not reveal past traffic.

use std::io;
use std::sync::Arc;
use std::time::Duration;

use blcks_encryption::{Key, Secret};
use hkdf::Hkdf;
use sha2::Sha256;
use snow::{Builder, HandshakeState, StatelessTransportState};
use tokio::io::{AsyncReadExt, AsyncWriteExt, BufReader, BufWriter};
use tokio::net::TcpStream;
use tokio::net::tcp::{OwnedReadHalf, OwnedWriteHalf};
use tokio::time::timeout;

const PROTOCOL: &str = "Noise_NNpsk0_25519_ChaChaPoly_BLAKE2s";
const PROLOGUE: &[u8] = b"blcks/v1";

/// Upper limit of the Noise protocol for a single frame, including the authentication tag.
const MAX_FRAME: usize = 65535;
const TAG: usize = 16;
/// Every frame starts with a byte that tells whether the message continues in the next one.
const MAX_CHUNK: usize = MAX_FRAME - TAG - 1;
const LAST_CHUNK: u8 = 0;
const MORE_CHUNKS: u8 = 1;

/// A peer that was silent for this long is considered gone.
const SILENCE_TIMEOUT: Duration = Duration::from_secs(15);

#[derive(Debug, thiserror::Error)]
pub(crate) enum TransportError {
    #[error("peer uses a different secret, is not a blcks node, or has too many new connections")]
    HandshakeRejected,
    #[error("no data received for {} seconds", SILENCE_TIMEOUT.as_secs())]
    Silent,
    #[error("invalid frame")]
    InvalidFrame,
    #[error(transparent)]
    Io(#[from] io::Error),
    #[error("encryption failed: {0}")]
    Noise(#[from] snow::Error),
}

#[derive(Clone)]
pub struct PreSharedKey(Arc<Key>);

impl PreSharedKey {
    pub fn derive(secret: &Secret) -> Self {
        Self(Arc::new(Key::new(|key| {
            Hkdf::<Sha256>::new(Some(PROLOGUE), secret.as_bytes())
                .expand(b"noise-psk", key)
                .expect("32 bytes is a valid HKDF-SHA256 output length");
        })))
    }

    fn handshake(&self) -> Result<Builder<'_>, snow::Error> {
        Builder::new(PROTOCOL.parse()?)
            .prologue(PROLOGUE)?
            .psk(0, self.0.as_bytes())
    }
}

/// Authenticates the peer: only a node that knows the secret can complete the handshake.
pub(crate) async fn initiate(
    mut stream: TcpStream,
    key: &PreSharedKey,
) -> Result<(Reader, Writer), TransportError> {
    let mut handshake = key.handshake()?.build_initiator()?;
    send_handshake(&mut stream, &mut handshake).await?;
    receive_handshake(&mut stream, &mut handshake).await?;
    split(stream, handshake)
}

/// The peer is only authenticated once a first message was received from it, because its part of
/// the handshake could be a replay.
pub(crate) async fn respond(
    mut stream: TcpStream,
    key: &PreSharedKey,
) -> Result<(Reader, Writer), TransportError> {
    let mut handshake = key.handshake()?.build_responder()?;
    receive_handshake(&mut stream, &mut handshake).await?;
    send_handshake(&mut stream, &mut handshake).await?;
    split(stream, handshake)
}

async fn send_handshake(
    stream: &mut TcpStream,
    handshake: &mut HandshakeState,
) -> Result<(), TransportError> {
    let mut buffer = [0; 256];
    let length = handshake.write_message(&[], &mut buffer)?;
    let mut frame = (length as u16).to_be_bytes().to_vec();
    frame.extend(&buffer[..length]);
    stream.write_all(&frame).await?;
    Ok(())
}

async fn receive_handshake(
    stream: &mut TcpStream,
    handshake: &mut HandshakeState,
) -> Result<(), TransportError> {
    let mut frame = [0; 256];
    let received = async {
        let length = stream.read_u16().await? as usize;
        let frame = frame.get_mut(..length).ok_or(io::ErrorKind::InvalidData)?;
        stream.read_exact(frame).await?;
        io::Result::Ok(length)
    };
    // Nodes close the connection without an answer if they can not decrypt the handshake.
    let length = received.await.map_err(|error| match error.kind() {
        io::ErrorKind::UnexpectedEof
        | io::ErrorKind::ConnectionReset
        | io::ErrorKind::InvalidData => TransportError::HandshakeRejected,
        _ => error.into(),
    })?;
    handshake
        .read_message(&frame[..length], &mut [0; 256])
        .map_err(|_| TransportError::HandshakeRejected)?;
    Ok(())
}

fn split(stream: TcpStream, handshake: HandshakeState) -> Result<(Reader, Writer), TransportError> {
    stream.set_nodelay(true)?;
    let cipher = Arc::new(handshake.into_stateless_transport_mode()?);
    let (read, write) = stream.into_split();
    Ok((
        Reader {
            stream: BufReader::new(read),
            cipher: cipher.clone(),
            nonce: 0,
            frame: Vec::new(),
            chunk: vec![0; MAX_FRAME],
        },
        Writer {
            stream: BufWriter::new(write),
            cipher,
            nonce: 0,
            chunk: Vec::new(),
            frame: vec![0; MAX_FRAME],
        },
    ))
}

pub(crate) struct Reader {
    stream: BufReader<OwnedReadHalf>,
    cipher: Arc<StatelessTransportState>,
    nonce: u64,
    /// The current frame, and its decrypted content.
    frame: Vec<u8>,
    chunk: Vec<u8>,
}

impl Reader {
    pub(crate) async fn receive(&mut self) -> Result<Vec<u8>, TransportError> {
        let mut message = Vec::new();
        loop {
            timeout(SILENCE_TIMEOUT, self.read_frame())
                .await
                .map_err(|_| TransportError::Silent)??;
            // The nonce is a counter, so replayed, reordered or dropped frames do not decrypt.
            let length = (self.cipher).read_message(self.nonce, &self.frame, &mut self.chunk)?;
            self.nonce += 1;

            let (kind, data) = self.chunk[..length]
                .split_first()
                .ok_or(TransportError::InvalidFrame)?;
            message.extend(data);
            match *kind {
                LAST_CHUNK => return Ok(message),
                MORE_CHUNKS => {}
                _ => return Err(TransportError::InvalidFrame),
            }
        }
    }

    async fn read_frame(&mut self) -> io::Result<()> {
        let length = self.stream.read_u16().await?;
        self.frame.resize(length.into(), 0);
        self.stream.read_exact(&mut self.frame).await?;
        Ok(())
    }
}

pub(crate) struct Writer {
    stream: BufWriter<OwnedWriteHalf>,
    cipher: Arc<StatelessTransportState>,
    nonce: u64,
    /// The content of the current frame, and the encrypted frame.
    chunk: Vec<u8>,
    frame: Vec<u8>,
}

impl Writer {
    pub(crate) async fn send(&mut self, message: &[u8]) -> Result<(), TransportError> {
        let mut chunks = message.chunks(MAX_CHUNK).peekable();
        while let Some(data) = chunks.next() {
            let kind = match chunks.peek() {
                Some(_) => MORE_CHUNKS,
                None => LAST_CHUNK,
            };
            self.chunk.clear();
            self.chunk.push(kind);
            self.chunk.extend(data);
            let length = (self.cipher).write_message(self.nonce, &self.chunk, &mut self.frame)?;
            self.nonce += 1;
            self.stream.write_u16(length as u16).await?;
            self.stream.write_all(&self.frame[..length]).await?;
        }
        self.stream.flush().await?;
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use tokio::net::TcpListener;

    use super::*;

    fn key(byte: u8) -> PreSharedKey {
        PreSharedKey(Arc::new(Key::new(|key| key.fill(byte))))
    }

    async fn connect(
        client: PreSharedKey,
        server: PreSharedKey,
    ) -> (
        Result<(Reader, Writer), TransportError>,
        Result<(Reader, Writer), TransportError>,
    ) {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let address = listener.local_addr().unwrap();
        tokio::join!(
            async { initiate(TcpStream::connect(address).await.unwrap(), &client).await },
            async { respond(listener.accept().await.unwrap().0, &server).await },
        )
    }

    #[tokio::test]
    async fn transfers_messages_larger_than_a_frame() {
        let (client, server) = connect(key(1), key(1)).await;
        let (mut client_reader, mut client_writer) = client.unwrap();
        let (mut server_reader, mut server_writer) = server.unwrap();

        for size in [1, MAX_CHUNK, MAX_CHUNK + 1, 1_000_000] {
            let message = vec![42; size];
            let (sent, received) =
                tokio::join!(client_writer.send(&message), server_reader.receive());
            sent.unwrap();
            assert!(received.unwrap() == message, "wrong message of size {size}");
        }
        server_writer.send(b"answer").await.unwrap();
        assert_eq!(client_reader.receive().await.unwrap(), b"answer");
    }

    #[tokio::test]
    async fn rejects_a_different_key_on_both_sides() {
        let (client, server) = connect(key(1), key(2)).await;
        assert!(matches!(client, Err(TransportError::HandshakeRejected)));
        assert!(matches!(server, Err(TransportError::HandshakeRejected)));
    }

    #[tokio::test]
    async fn rejects_replayed_frames() {
        let (client, server) = connect(key(1), key(1)).await;
        let (_client_reader, mut client_writer) = client.unwrap();
        let (mut server_reader, _server_writer) = server.unwrap();
        client_writer.send(b"message").await.unwrap();
        client_writer.nonce = 0;
        client_writer.send(b"message").await.unwrap();

        assert_eq!(server_reader.receive().await.unwrap(), b"message");
        assert!(server_reader.receive().await.is_err());
    }
}
