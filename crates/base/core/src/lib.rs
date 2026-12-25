//! What the parts of a node have in common.

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

pub mod key;
pub mod progress;
pub mod registry;
pub mod secret;
pub mod storage;
