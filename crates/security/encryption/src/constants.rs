//! All constants of this crate (CODE-1).

// Envelope encryption.

pub const NONCE: usize = 24;
pub const TAG: usize = 16;
/// An encrypted data key with its nonce and tag.
pub const SEALED_KEY: usize = NONCE + KEY + TAG;

// Keys.

pub const KEY: usize = 32;

// Secrets.

/// Minimum estimated entropy, in bits, a secret must have to be accepted.
pub(crate) const MIN_ENTROPY_BITS: f64 = 128.0;
