//! All constants of this crate (CODE-1).

// Keys of the replicated data.

/// Everything that is replicated for modules. The API must not show these keys, because the values can be
/// secret.
pub const PREFIX: &str = "modules/";
