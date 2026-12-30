//! Reads and writes files whose content is only readable with the secret.
//!
//! Every file has its own random data key (DATA-2), and consists of two parts:
//!
//! - `<ID>.data`: the content, see [`content`]
//! - `<ID>.meta`: the data key and any metadata, see [`metadata`]

// One of the two parts that can use the disk (DATA-3).
#![allow(clippy::disallowed_methods, clippy::disallowed_types)]

mod constants;
mod content;
mod data_directory;
mod files;
mod metadata;
pub mod rotation_marker;

pub use self::content::DecryptingReader;
pub use self::data_directory::{DataDirectory, Usage};
pub use self::files::{EncryptedFiles, FileKey, FoundFiles, KeyChange, NewContent, Part};
