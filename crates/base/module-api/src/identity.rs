//! What identifies a module.

use std::fmt;

/// Unique for each instance of a module on a node (MODULE-1). The stored data of a module is found by it, so it must never
/// change (MODULE-2).
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub struct ModuleId(&'static str);

impl ModuleId {
    /// Panics if the ID is not valid, so it does not compile if it is used for a constant.
    pub const fn new(id: &'static str) -> Self {
        check_name(id);
        Self(id)
    }

    pub const fn as_str(&self) -> &'static str {
        self.0
    }
}

/// Panics if the name can not be the ID of a module (MODULE-1).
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

impl fmt::Display for ModuleId {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        self.0.fmt(f)
    }
}

#[cfg(test)]
mod tests {
    use std::panic::catch_unwind;

    use super::*;

    #[test]
    fn module_1_allows_only_valid_ids() {
        for id in ["a", "cluster", "node-object-data", "s3"] {
            assert_eq!(ModuleId::new(id).to_string(), id);
        }
        for id in ["", "3s", "-a", "Cluster", "a_b", "a/b", "..", "a.b", "ä"] {
            assert!(catch_unwind(|| ModuleId::new(id)).is_err(), "{id}");
        }
    }
}
