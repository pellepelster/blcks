//! What an administrator can change while a node runs (MODULE-6). Independent of where the values are
//! stored, and how they are changed.

mod description;
mod name;
#[cfg(test)]
mod tests;
mod values;

use std::error::Error;

use async_trait::async_trait;

pub use self::description::{Choice, EnabledSetting, ModuleSettings, Setting, SettingType, accept};
pub use self::name::SettingName;
pub use self::values::{SettingChanges, Settings};

type BoxError = Box<dyn Error + Send + Sync>;

/// Where a module gets its own settings from, and no others (MODULE-6).
#[async_trait]
pub trait SettingsSource: Send + Sync + 'static {
    /// The current values as this node knows them. They can change at any time, so they must not be kept.
    /// `None` while the module is turned off (MODULE-8).
    async fn settings(&self) -> Result<Option<Settings>, BoxError>;

    /// Whether the module is turned on.
    async fn is_on(&self) -> Result<bool, BoxError> {
        Ok(self.settings().await?.is_some())
    }
}
