//! Interfaces of the parts a node is made of.

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

mod constants;
mod directory;
mod identity;
pub mod keys;
mod model;
mod parameters;
mod progress;
mod settings;
#[cfg(feature = "testing")]
pub mod testing;

use std::error::Error;
use std::future::pending;
use std::sync::Arc;

use async_trait::async_trait;
use blcks_endpoint::Endpoint;
use blcks_problem::Problem;
use blcks_settings::{SettingChanges, Settings};
use schemars::{Schema, SchemaGenerator};

pub use self::directory::ControllerDataDirectory;
pub use self::identity::{ModuleGroup, ModuleId, ModuleType, module_key, module_path};
pub use self::model::{Health, HealthStatus};
pub use self::parameters::{InvalidParameter, ModuleParameters, Parameter, ParameterValues};
pub use self::progress::{Progress, Step, Stopped};
pub use self::settings::{
    ConfigurationSource, EnabledSetting, ModuleSettings, UserSettingsSource, all_configuration,
    check_descriptions, is_enabled,
};

pub type BoxError = Box<dyn Error + Send + Sync>;

/// A part of a node. The program ends as soon as one of them does.
#[async_trait]
pub trait Module: Send + Sync + 'static {
    /// Never the same for different kinds of modules, and never changes (MODULE-1).
    fn module_type(&self) -> ModuleType;

    /// Different for each module of the same type, and never changes (MODULE-2). Only has to
    /// be implemented if a node can have more than one of them, then all of them need one.
    fn id(&self) -> Option<ModuleId> {
        None
    }

    /// Comes before the type in the paths of the API (MODULE-5).
    fn group(&self) -> Option<ModuleGroup> {
        None
    }

    /// Shown as a title, e.g. in the console, and in the output of the program. Begins with a capital letter.
    fn name(&self) -> &'static str;

    /// Prepares everything that is needed to use this part, e.g. repairs what is damaged. Called before
    /// `start`. The program ends if it fails. If it takes some time, it has to report its progress, and
    /// must end when that fails.
    async fn pre_start(&self, _progress: Progress) -> Result<(), BoxError> {
        Ok(())
    }

    /// The ongoing work of this part. Only begins once `pre_start` of all parts has ended. The program
    /// ends when this does. By default, there is nothing to do in the background.
    async fn start(self: Arc<Self>) -> Result<(), BoxError> {
        // The module is not dropped until the program ends.
        pending().await
    }

    /// Whether this part works right now (MODULE-4). Only called after `pre_start`, and also while
    /// `start` runs, but not while the module is turned off (MODULE-8). It counts as unavailable if it
    /// takes too long.
    async fn health(&self) -> Health;

    /// Describes the details of `health` for the API, which is `()` for a module without any.
    fn health_schema(&self, generator: &mut SchemaGenerator) -> Schema;

    /// What the API offers of this module, in addition to its health and its settings (API-11). The paths are
    /// below the one of the module (MODULE-5). All of them need a token, and answer 409 while the module is
    /// turned off (MODULE-8). By default, there are none.
    fn endpoints(self: Arc<Self>) -> Vec<Endpoint> {
        Vec::new()
    }

    /// What an administrator can change while the node runs, for everybody (MODULE-6). Always the same. By
    /// default, there is nothing to change.
    fn configuration(&self) -> Option<&'static ModuleSettings> {
        None
    }

    /// What each user can change for themselves while the node runs (SETTINGS-2). Always the same, and never secret. By
    /// default, there is nothing to change.
    fn user_settings(&self) -> Option<&'static ModuleSettings> {
        None
    }

    /// Lets an administrator turn off the whole module (MODULE-8). Always the same. By default, it is
    /// always on.
    fn enabled_setting(&self) -> Option<&'static EnabledSetting> {
        None
    }

    /// Where this module gets its own settings from. Needed if it can be turned off (MODULE-8).
    fn configuration_source(&self) -> Option<&dyn ConfigurationSource> {
        None
    }

    /// Adds what has to change together with the changes of an administrator, e.g. removes a secret that was only
    /// for the old values. Called before `check_configuration`.
    fn complete_changes(&self, _old: &Settings, _changes: &mut SettingChanges) {}

    /// Tells everything that is wrong with new values that are valid on their own, e.g. because they do
    /// not fit together (API-5). They must not contain secrets. If another value was not valid, it still has the
    /// old value, so a problem that depends on it has to tell this with `needs`.
    async fn check_configuration(&self, _old: &Settings, _new: &Settings) -> Vec<Problem> {
        Vec::new()
    }
}
