//! What identifies a module.

use std::fmt;

use blcks_base::check_id;

use crate::Module;

/// The kind of a module, never the same for different kinds (MODULE-1). The stored data of a module is
/// found by it, so it must never change (MODULE-1).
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

/// Different for all modules of the same type on a node, and never changes. Only modules that share a type have
/// one (MODULE-2).
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub struct ModuleId(&'static str);

impl ModuleId {
    /// Panics if the ID is not valid, so it does not compile if it is used for a constant.
    pub const fn new(id: &'static str) -> Self {
        check_id(id);
        Self(id)
    }

    pub(crate) const fn as_str(&self) -> &'static str {
        self.0
    }
}

/// What modules have in common that do the same task in different ways (MODULE-5).
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub struct ModuleGroup(&'static str);

impl ModuleGroup {
    /// Panics if the group is not valid, so it does not compile if it is used for a constant.
    pub const fn new(group: &'static str) -> Self {
        check_id(group);
        Self(group)
    }
}

/// What the API paths of a module start with (MODULE-5), e.g. `cluster` or
/// `login/admin-token/second`.
pub fn module_path(module: &(impl Module + ?Sized)) -> String {
    let mut path = module.module_type().to_string();
    if let Some(group) = module.group() {
        path = format!("{group}/{path}");
    }
    if let Some(id) = module.id() {
        path = format!("{path}/{id}");
    }
    path
}

/// What a module is called in the health, different for each module of a node: its type, followed by a dot
/// and its ID if it has one.
pub fn module_key(module: &(impl Module + ?Sized)) -> String {
    let module_type = module.module_type();
    match module.id() {
        // Neither can contain a dot.
        Some(id) => format!("{module_type}.{id}"),
        None => module_type.to_string(),
    }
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
    fn module_1_module_2_module_5_naming_1_allow_only_valid_names() {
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
