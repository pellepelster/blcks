//! Where everything in the data directory of a node is stored.

use std::path::{Path, PathBuf};

use blcks_base::check_id;

use crate::{ModuleId, ModuleType};

/// The data directory of a node (DATA-1). Only builds paths, and never uses the disk.
#[derive(Clone, Debug)]
pub struct ControllerDataDirectory(PathBuf);

impl ControllerDataDirectory {
    pub fn new(controller_data_dir: impl Into<PathBuf>) -> Self {
        Self(controller_data_dir.into())
    }

    pub fn path(&self) -> &Path {
        &self.0
    }

    /// Contains everything that a module stores (MODULE-3).
    pub(crate) fn module(&self, module_type: ModuleType, id: Option<ModuleId>) -> PathBuf {
        let mut path = self.0.join("modules").join(module_type.as_str());
        // Only modules that share a type have one (MODULE-2).
        if let Some(id) = id {
            path.push(id.as_str());
        }
        path
    }

    /// Contains an object storage of a module. The name is like the one of a database.
    pub fn objects(&self, module_type: ModuleType, id: Option<ModuleId>, name: &str) -> PathBuf {
        check_id(name);
        self.module(module_type, id).join(name)
    }

    /// The name has the same form as the ID of a module. Panics if it has not, because it could lead to
    /// another directory (MODULE-3).
    pub fn database(&self, module_type: ModuleType, id: Option<ModuleId>, name: &str) -> PathBuf {
        check_id(name);
        self.module(module_type, id).join(format!("{name}.db"))
    }

    /// Belongs to no module.
    pub fn rotation_marker(&self) -> PathBuf {
        self.0.join("rotation")
    }
}

#[cfg(test)]
mod tests {
    use std::panic::catch_unwind;

    use super::*;

    const MODULE: ModuleType = ModuleType::new("a");

    #[test]
    fn module_3_builds_paths_in_the_directory_of_a_module() {
        let directory = ControllerDataDirectory::new("/data");
        assert_eq!(directory.path(), Path::new("/data"));
        assert_eq!(directory.module(MODULE, None), Path::new("/data/modules/a"));
        assert_eq!(
            directory.objects(MODULE, None, "b"),
            Path::new("/data/modules/a/b")
        );
        assert_eq!(
            directory.database(MODULE, Some(ModuleId::new("c")), "b"),
            Path::new("/data/modules/a/c/b.db")
        );
        assert_eq!(directory.rotation_marker(), Path::new("/data/rotation"));
    }

    #[test]
    fn allows_only_plain_names() {
        let directory = ControllerDataDirectory::new("/data");
        for name in ["", ".", "..", "../b", "/b", "b/c", "b.db"] {
            let database = || directory.database(MODULE, None, name);
            let objects = || directory.objects(MODULE, None, name);
            assert!(catch_unwind(database).is_err(), "{name}");
            assert!(catch_unwind(objects).is_err(), "{name}");
        }
    }
}
