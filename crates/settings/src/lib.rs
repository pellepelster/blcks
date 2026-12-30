//! What an administrator can change while a node runs (MODULE-6). Independent of where the values are
//! stored, and how they are changed.

mod description;
mod name;
#[cfg(test)]
mod tests;
pub mod texts;
mod values;

pub use self::description::{Choice, Setting, SettingType, accept};
pub use self::name::SettingName;
pub use self::values::{SettingChanges, Settings};
