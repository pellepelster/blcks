//! The secret of the cluster, keys in memory, and the encryption of stored data. It does not use the
//! disk itself.

// Tests read what the kernel knows about the memory of a key, which is not data of a node (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods))]

pub mod envelope;
pub mod key;
pub mod secret;
