//! Types that are shared by all parts of a node.

use std::collections::BTreeMap;
use std::fmt;
use std::net::Ipv6Addr;
use std::str::FromStr;

use serde::{Deserialize, Serialize};

/// Identifies a node within Raft. Random and never shown, because it has to stay unique even if two
/// nodes are started with the same node ID.
pub type RaftId = u64;
/// The replicated key-value pairs.
pub type Data = BTreeMap<String, String>;

openraft::declare_raft_types!(
    pub TypeConfig:
        D = Command,
        R = (),
        NodeId = RaftId,
        Node = Member,
);

/// A change of the replicated data. Applying the same change twice has no further effect.
#[derive(Clone, Debug, Serialize, Deserialize)]
pub enum Command {
    Set { key: String, value: String },
    Delete { key: String },
}

impl fmt::Display for Command {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::Set { key, .. } => write!(f, "set {key}"),
            Self::Delete { key } => write!(f, "delete {key}"),
        }
    }
}

#[derive(Clone, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct Member {
    /// Chosen by the user, unique within the cluster.
    pub node_id: String,
    /// Where other nodes can connect to, `None` if the node only opens connections itself.
    pub address: Option<PeerAddress>,
}

/// Node IDs follow the rules of hostnames, which they default to.
pub fn parse_node_id(value: &str) -> Result<String, &'static str> {
    let valid = |c: char| c.is_ascii_alphanumeric() || matches!(c, '.' | '-' | '_');
    if value.is_empty() || value.len() > 253 {
        return Err("it needs to have 1 to 253 characters");
    }
    if !value.chars().all(valid) {
        return Err("only letters, digits, '.', '-' and '_' are allowed");
    }
    Ok(value.to_string())
}

/// A `host:port` pair. The host is resolved on every connection attempt.
#[derive(Clone, Debug, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(transparent)]
pub struct PeerAddress(String);

impl PeerAddress {
    pub fn as_str(&self) -> &str {
        &self.0
    }
}

impl FromStr for PeerAddress {
    type Err = &'static str;

    fn from_str(value: &str) -> Result<Self, Self::Err> {
        let (host, port) = value
            .rsplit_once(':')
            .ok_or("expected <host:port>, the port is missing")?;
        if !port.parse::<u16>().is_ok_and(|port| port != 0) {
            return Err("expected <host:port>, the port is invalid");
        }
        let valid_host = match host.strip_prefix('[') {
            Some(rest) => rest
                .strip_suffix(']')
                .is_some_and(|ip| ip.parse::<Ipv6Addr>().is_ok()),
            None if host.contains(':') => {
                return Err("IPv6 addresses need brackets, e.g. [fd00::5]:8080");
            }
            None => {
                !host.is_empty()
                    && host
                        .chars()
                        .all(|c| c.is_ascii_alphanumeric() || matches!(c, '.' | '-' | '_'))
            }
        };
        if !valid_host {
            return Err("expected <host:port>, the host is invalid");
        }
        Ok(Self(value.to_string()))
    }
}

impl fmt::Display for PeerAddress {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        self.0.fmt(f)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn tells_what_is_wrong_with_a_node_id() {
        for valid in ["a", "node-1.example.com", "Node_1", &"a".repeat(253)] {
            assert_eq!(parse_node_id(valid).unwrap(), valid);
        }
        for invalid in ["", &"a".repeat(254)] {
            assert!(parse_node_id(invalid).unwrap_err().contains("1 to 253"));
        }
        for invalid in ["a b", "a/b", "ä"] {
            assert!(parse_node_id(invalid).unwrap_err().contains("only letters"));
        }
    }

    #[test]
    fn parses_peer_addresses() {
        for valid in ["10.0.0.5:8080", "node-1.example.com:1", "[fd00::5]:8080"] {
            assert!(valid.parse::<PeerAddress>().is_ok(), "rejected {valid}");
        }
        for invalid in [
            "",
            "10.0.0.5",
            ":8080",
            "host:",
            "host:0",
            "host:65536",
            "fd00::5:8080",
            "[host]:1",
            "https://host:1",
            "user@host:1",
        ] {
            assert!(
                invalid.parse::<PeerAddress>().is_err(),
                "accepted {invalid}"
            );
        }
    }
}
