//! Interfaces of the parts a node is made of.

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

mod directory;
mod health;
mod identity;
mod progress;

use std::error::Error;
use std::future::pending;
use std::sync::Arc;

use async_trait::async_trait;
use blcks_settings::{AllSettings, EnabledSetting, ModuleSettings, SettingValues, SettingsSource};
use schemars::{Schema, SchemaGenerator};

pub use self::directory::ControllerDataDirectory;
pub use self::health::{Health, HealthStatus};
pub use self::identity::{
    ModuleGroup, ModuleId, ModuleType, module_key, module_path, module_type_key,
};
pub use self::progress::{Progress, Step, Stopped};

pub type BoxError = Box<dyn Error + Send + Sync>;

/// A part of a node. The program ends as soon as one of them does.
#[async_trait]
pub trait Module: Send + Sync + 'static {
    /// Never the same for different kinds of modules (MODULE-1), and never changes (MODULE-3).
    fn module_type(&self) -> ModuleType;

    /// Different for each module of the same type (MODULE-2), and never changes (MODULE-3). Only has to
    /// be implemented if a node can have more than one of them.
    fn id(&self) -> ModuleId {
        ModuleId::DEFAULT
    }

    /// Comes before the type in the paths of the API (MODULE-11).
    fn group(&self) -> Option<ModuleGroup> {
        None
    }

    /// Shown in the output of the program.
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

    /// Whether this part works right now (MODULE-6). Only called after `pre_start`, and also while
    /// `start` runs, but not while the module is turned off (MODULE-14). It counts as unavailable if it
    /// takes too long.
    async fn health(&self) -> Health;

    /// Describes the details of `health` for the API, which is `()` for a module without any.
    fn details_schema(&self, generator: &mut SchemaGenerator) -> Schema;

    /// What an administrator can change while the node runs (MODULE-12). Always the same. By default,
    /// there is nothing to change.
    fn settings(&self) -> Option<&'static ModuleSettings> {
        None
    }

    /// Lets an administrator turn off the whole module (MODULE-14). Always the same. By default, it is
    /// always on.
    fn enabled_setting(&self) -> Option<&'static EnabledSetting> {
        None
    }

    /// Where this module gets its own settings from. Needed if it can be turned off (MODULE-14).
    fn settings_source(&self) -> Option<&dyn SettingsSource> {
        None
    }

    /// Tells everything that is wrong with new values that are valid on their own, e.g. because they do
    /// not fit together. The messages must not contain secrets.
    async fn check_settings(&self, _old: &SettingValues, _new: &SettingValues) -> Vec<String> {
        Vec::new()
    }
}

/// Everything that can be changed of a module, which is described by two functions.
pub fn all_settings(module: &(impl Module + ?Sized)) -> AllSettings {
    AllSettings {
        enabled: module.enabled_setting(),
        settings: module.settings(),
    }
}

/// Whether a module is turned on, as this node knows it (MODULE-14). `None` if it can not be turned off.
pub async fn is_enabled(module: &(impl Module + ?Sized)) -> Result<Option<bool>, BoxError> {
    if module.enabled_setting().is_none() {
        return Ok(None);
    }
    let source = module.settings_source();
    let source = source.ok_or("the module does not know its settings")?;
    Ok(Some(source.values().await?.is_some()))
}
