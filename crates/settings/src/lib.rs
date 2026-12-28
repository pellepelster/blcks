//! What an administrator can change while a node runs (MODULE-12). Independent of where the values are
//! stored, and how they are changed.

mod description;
#[cfg(test)]
mod tests;
mod values;

use std::error::Error;

use async_trait::async_trait;

pub use self::description::{
    AllSettings, Choice, EnabledSetting, ModuleSettings, Setting, SettingType,
};
pub use self::values::SettingValues;

type BoxError = Box<dyn Error + Send + Sync>;

/// Where a module gets its own settings from, and no others (MODULE-12).
#[async_trait]
pub trait SettingsSource: Send + Sync + 'static {
    /// The current values as this node knows them. They can change at any time, so they must not be kept.
    /// `None` while the module is turned off (MODULE-14).
    async fn values(&self) -> Result<Option<SettingValues>, BoxError>;
}

/// Panics if the name is not a valid domain label, as all IDs are (NAMING-1), so it does not compile if it
/// is used for a constant.
pub const fn check_id(name: &str) {
    let bytes = name.as_bytes();
    assert!(
        !bytes.is_empty() && bytes[0].is_ascii_lowercase(),
        "the name needs to start with a letter from a to z"
    );
    assert!(bytes.len() <= 63, "the name can have at most 63 characters");
    assert!(
        bytes[bytes.len() - 1] != b'-',
        "the name can not end with -"
    );
    let mut index = 0;
    while index < bytes.len() {
        assert!(
            matches!(bytes[index], b'a'..=b'z' | b'0'..=b'9' | b'-'),
            "the name can only have the characters a-z, 0-9 and -"
        );
        index += 1;
    }
}
