//! Files in the data directory, whose content is only readable with the secret.

pub mod envelope;
pub mod private_files;

use std::io;

use blcks_module_api::BoxError;

pub use self::envelope::StorageKey;

/// Runs something that blocks the thread, e.g. because it uses files.
pub async fn run_blocking<T: Send + 'static>(
    action: impl FnOnce() -> Result<T, BoxError> + Send + 'static,
) -> io::Result<T> {
    tokio::task::spawn_blocking(action).await?.map_err(|error| {
        match error.downcast::<io::Error>() {
            Ok(error) => *error,
            Err(error) => io::Error::other(error),
        }
    })
}
