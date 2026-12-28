//! What identifies a setting of a module.

use std::borrow::Cow;
use std::fmt;

use blcks_base::{check_id, problem_of_id};
use schemars::JsonSchema;
use serde::Serialize;

/// The name of a setting, different for all settings of a module. The stored value is found by it, so it
/// must never change.
#[derive(Clone, Debug, PartialEq, Eq, PartialOrd, Ord, Serialize, JsonSchema)]
#[serde(transparent)]
pub struct SettingName(Cow<'static, str>);

impl SettingName {
    /// Panics if the name is not valid (NAMING-1), so it does not compile if it is used for a constant.
    pub const fn new(name: &'static str) -> Self {
        check_id(name);
        Self(Cow::Borrowed(name))
    }

    /// A name from outside, `None` if it is not valid.
    pub fn parse(name: &str) -> Option<Self> {
        let valid = problem_of_id(name).is_none();
        valid.then(|| Self(Cow::Owned(name.to_string())))
    }

    pub fn as_str(&self) -> &str {
        &self.0
    }
}

impl fmt::Display for SettingName {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        self.0.fmt(f)
    }
}
