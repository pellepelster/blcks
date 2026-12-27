//! What identifies a module.

use std::fmt;

use crate::Module;

/// The kind of a module, never the same for different kinds (MODULE-1). The stored data of a module is
/// found by it, so it must never change (MODULE-3).
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub struct ModuleType(&'static str);

impl ModuleType {
    /// Panics if the type is not valid, so it does not compile if it is used for a constant.
    pub const fn new(module_type: &'static str) -> Self {
        check_name(module_type);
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
        check_name(id);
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
        check_name(group);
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
    let (module_type, id) = (module.module_type(), module.id());
    if id == ModuleId::DEFAULT {
        return module_type.to_string();
    }
    // Neither can contain a dot.
    format!("{module_type}.{id}")
}

/// Panics if the name can not be the type, the ID or the group of a module (SYSTEM-1).
pub(crate) const fn check_name(name: &str) {
    let bytes = name.as_bytes();
    assert!(
        !bytes.is_empty() && bytes[0].is_ascii_lowercase(),
        "the name needs to start with a letter from a to z"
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
    fn module_1_module_2_module_11_system_1_allow_only_valid_names() {
        for name in ["a", "cluster", "node-object-data", "s3"] {
            assert_eq!(ModuleType::new(name).to_string(), name);
            assert_eq!(ModuleId::new(name).as_str(), name);
        }
        for name in ["", "3s", "-a", "Cluster", "a_b", "a/b", "..", "a.b", "ä"] {
            assert!(catch_unwind(|| ModuleType::new(name)).is_err(), "{name}");
            assert!(catch_unwind(|| ModuleId::new(name)).is_err(), "{name}");
            assert!(catch_unwind(|| ModuleGroup::new(name)).is_err(), "{name}");
        }
    }
}
