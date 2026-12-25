//! Interfaces of the parts a node is made of.

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

mod directory;
mod health;
mod identity;
mod progress;

use std::error::Error;
use std::future::{pending, ready};
use std::sync::Arc;

pub use self::directory::ControllerDataDirectory;
pub use self::health::{Health, HealthStatus};
pub use self::identity::ModuleId;
pub use self::progress::{Progress, Step, Stopped};

pub type BoxError = Box<dyn Error + Send + Sync>;

/// A part of a node. The program ends as soon as one of them does.
pub trait Module: Send + Sync + 'static {
    /// Different for each instance of a module (MODULE-1), and never changes (MODULE-2).
    fn id(&self) -> ModuleId;

    /// Shown in the output of the program.
    fn name(&self) -> &'static str;

    /// Prepares everything that is needed to use this part, e.g. repairs what is damaged. Called before
    /// `start`. The program ends if it fails. If it takes some time, it has to report its progress, and
    /// must end when that fails.
    fn pre_start(&self, _progress: Progress) -> impl Future<Output = Result<(), BoxError>> + Send {
        ready(Ok(()))
    }

    /// The ongoing work of this part. Only begins once `pre_start` of all parts has ended. The program
    /// ends when this does. By default, there is nothing to do in the background.
    fn start(self: Arc<Self>) -> impl Future<Output = Result<(), BoxError>> + Send {
        async move {
            // Not dropped until the program ends.
            let _module = self;
            pending().await
        }
    }

    /// Whether this part works right now (MODULE-6). Only called after `pre_start`, and also while
    /// `start` runs. It counts as unavailable if it takes too long.
    fn health(&self) -> impl Future<Output = Health> + Send;
}
