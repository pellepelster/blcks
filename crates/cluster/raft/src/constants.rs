//! All constants of this crate (CODE-1).

use std::time::Duration;

use blcks_database_sqlite::{Migration, migration};

// The health of the network.

pub(crate) const HEALTH_TIMEOUT: Duration = Duration::from_secs(2);

// The health of the nodes.

pub(crate) const REFRESH_INTERVAL: Duration = Duration::from_secs(10);
/// Nodes answer from memory, so they do not need long.
pub(crate) const STATUS_TIMEOUT: Duration = Duration::from_secs(2);

// The stored key-value pairs.

pub(crate) const SET_SQL: &str = "INSERT OR REPLACE INTO key_value (key, value) VALUES (?1, ?2)";

/// The only one that this node can read, and the one that it writes.
pub(crate) const SNAPSHOT_VERSION: u32 = 1;

// Changes of key-value pairs.

/// How often a change is tried if others change the same value. Together, this is longer than a node
/// usually lags behind the leader.
pub(crate) const MAX_ATTEMPTS: usize = 10;
pub(crate) const RETRY_DELAY: Duration = Duration::from_millis(100);

// A connection to a peer.

pub(crate) const HEARTBEAT_INTERVAL: Duration = Duration::from_secs(5);

// Requests of Raft.

/// Openraft only allows the time between two heartbeats, which is not enough for large entries. They
/// would be sent again and again. If the connection is lost, it ends earlier.
pub(crate) const ENTRIES_TIMEOUT: Duration = Duration::from_secs(60);

// The encrypted transport.

pub(crate) const PROTOCOL: &str = "Noise_NNpsk0_25519_ChaChaPoly_BLAKE2s";
pub(crate) const PROLOGUE: &[u8] = b"blcks/v1";

/// Upper limit of the Noise protocol for a single frame, including the authentication tag.
pub(crate) const MAX_FRAME: usize = 65535;
pub(crate) const TAG: usize = 16;
/// Every frame starts with a byte that tells whether the message continues in the next one.
pub(crate) const MAX_CHUNK: usize = MAX_FRAME - TAG - 1;
pub(crate) const LAST_CHUNK: u8 = 0;
pub(crate) const MORE_CHUNKS: u8 = 1;

/// A peer that was silent for this long is considered gone.
pub(crate) const SILENCE_TIMEOUT: Duration = Duration::from_secs(15);

// Changes.

pub(crate) const WRITE_TIMEOUT: Duration = Duration::from_secs(10);

// Connections to other nodes.

/// Connections that are not authenticated yet, so that nobody can block others without knowing the secret.
pub(crate) const MAX_HANDSHAKES: usize = 256;
pub(crate) const MAX_HANDSHAKES_PER_CLIENT: usize = 16;
pub(crate) const CONNECT_TIMEOUT: Duration = Duration::from_secs(10);
pub(crate) const MIN_RETRY_DELAY: Duration = Duration::from_millis(250);
/// Short enough to not delay elections much after an outage.
pub(crate) const MAX_RETRY_DELAY: Duration = Duration::from_secs(5);
/// For problems that do not go away by themselves, like a different secret.
pub(crate) const MISCONFIGURED_RETRY_DELAY: Duration = Duration::from_secs(30);
/// Before that, the peer could also have closed the connection because it had too many handshakes.
pub(crate) const MISCONFIGURED_AFTER: Duration = Duration::from_secs(30);

// Joining the cluster.

pub(crate) const JOIN_INTERVAL: Duration = Duration::from_millis(500);

// The node.

pub(crate) const JOIN_TIMEOUT: Duration = Duration::from_secs(30);

// The log.

/// Entries that are read, and sent to another node, at once. So slow connections are not blocked for
/// long. A single entry can be larger.
pub(crate) const MAX_ENTRIES_SIZE: usize = 1024 * 1024;

// The database.

/// The log and the key-value pairs are in the same database, so that a change is stored together with the
/// information that it was applied.
///
/// A new one is also needed if the format of the JSON in the tables changes. Each node applies it at
/// another time, so it can change how something is stored, but not what it means.
pub(crate) const MIGRATIONS: &[Migration] = &[migration!("V1__create_tables")];

// Keys of the meta table
pub(crate) const RAFT_ID: &str = "raft_id";
pub(crate) const CLUSTER_ID: &str = "cluster_id";
pub(crate) const VOTE: &str = "vote";
pub(crate) const LAST_PURGED: &str = "last_purged";
pub(crate) const LAST_APPLIED: &str = "last_applied";
pub(crate) const LAST_MEMBERSHIP: &str = "last_membership";
pub(crate) const SNAPSHOT: &str = "snapshot";
