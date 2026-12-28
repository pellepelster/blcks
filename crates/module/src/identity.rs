//! What identifies a module.

use std::fmt;

use blcks_settings::check_id;

use crate::Module;

/// The kind of a module, never the same for different kinds (MODULE-1). The stored data of a module is
/// found by it, so it must never change (MODULE-3).
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub struct ModuleType(&'static str);

impl ModuleType {
    /// Panics if the type is not valid, so it does not compile if it is used for a constant.
    pub const fn new(module_type: &'static str) -> Self {
        check_id(module_type);
        Self(module_type)
    }

    pub(crate) const fn as_str(&self) -> &'static str {
        self.0
    }
}

/// Different for all modules of the same type on a node (MODULE-2), and never changes (MODULE-3).
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub struct ModuleId(&'static str);

impl ModuleId {
    /// Used by all modules that do not set a different one.
    pub const DEFAULT: Self = Self::new("default");

    /// Panics if the ID is not valid, so it does not compile if it is used for a constant.
    pub const fn new(id: &'static str) -> Self {
        check_id(id);
        Self(id)
    }

    pub(crate) const fn as_str(&self) -> &'static str {
        self.0
    }
}

/// What modules have in common that do the same task in different ways (MODULE-11).
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub struct ModuleGroup(&'static str);

impl ModuleGroup {
    /// Panics if the group is not valid, so it does not compile if it is used for a constant.
    pub const fn new(group: &'static str) -> Self {
        check_id(group);
        Self(group)
    }
}

/// What the API paths of a module start with (MODULE-10, MODULE-11), e.g. `cluster` or
/// `login/admin-token/second`.
pub fn module_path(module: &(impl Module + ?Sized)) -> String {
    let mut path = module.module_type().to_string();
    if let Some(group) = module.group() {
        path = format!("{group}/{path}");
    }
    if module.id() != ModuleId::DEFAULT {
        path = format!("{path}/{}", module.id());
    }
    path
}

/// What a module is called in the health, different for each module of a node: its type, followed by a dot
/// and its ID if that is not the default one.
pub fn module_key(module: &(impl Module + ?Sized)) -> String {
    module_type_key(module.module_type(), module.id())
}

/// The same as `module_key`, for a module that does not exist yet.
pub fn module_type_key(module_type: ModuleType, id: ModuleId) -> String {
    if id == ModuleId::DEFAULT {
        return module_type.to_string();
    }
    // Neither can contain a dot.
    format!("{module_type}.{id}")
}

impl fmt::Display for ModuleType {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        self.0.fmt(f)
    }
}

impl fmt::Display for ModuleId {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        self.0.fmt(f)
    }
}

impl fmt::Display for ModuleGroup {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        self.0.fmt(f)
    }
}

#[cfg(test)]
mod tests {
    use std::panic::catch_unwind;

    use super::*;

    #[test]
    fn module_1_module_2_module_11_naming_1_allow_only_valid_names() {
        let name = |length| &*"a".repeat(length).leak();
        for name in ["a", "cluster", "node-object-data", "s3", "a--b", name(63)] {
            assert_eq!(ModuleType::new(name).to_string(), name);
            assert_eq!(ModuleId::new(name).as_str(), name);
        }
        let wrong = [
            "", "3s", "-a", "a-", "-", "Cluster", "a_b", "a/b", "..", "a.b", "ä",
        ];
        for name in wrong.into_iter().chain([name(64)]) {
            assert!(catch_unwind(|| ModuleType::new(name)).is_err(), "{name}");
            assert!(catch_unwind(|| ModuleId::new(name)).is_err(), "{name}");
            assert!(catch_unwind(|| ModuleGroup::new(name)).is_err(), "{name}");
        }
    }
}
