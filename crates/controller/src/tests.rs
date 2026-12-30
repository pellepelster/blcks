//! Checks what applies to all parts of a node together.

use std::fs;
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::time::Duration;

use async_trait::async_trait;
use blcks_authentication::{KnownUser, UserDirectory};
use blcks_core::NodeHealth;
use blcks_encryption::Secret;
use blcks_encryption::envelope::StorageKey;
use blcks_module::{
    BoxError, ControllerDataDirectory, Module, Progress, SettingsSource, UserSettingsSource,
};
use blcks_module_cluster::testing;
use blcks_module_grocery::{GroceryModule, GroceryStorage};
use blcks_module_openrouter::{OpenRouterModule, OpenRouterParameters};
use blcks_raft::{KeyValueStore, Node};
use blcks_settings::Settings;
use tempfile::TempDir;
use tokio::runtime::Runtime;
use tokio::time::sleep;

fn secret() -> Secret {
    Secret::new("0123456789abcdef".repeat(2)).unwrap()
}

/// The node gets its own runtime, so that shutting it down stops the node like a crash would.
async fn start(directory: &Path) -> (Runtime, Arc<Node>) {
    let runtime = Runtime::new().unwrap();
    let directory = directory.to_path_buf();
    let node = runtime
        .spawn(async move {
            let cluster = testing::start_node(&directory, NodeHealth::default()).await;
            let node = cluster.node.clone();
            tokio::spawn(Arc::new(cluster).start());
            node
        })
        .await
        .unwrap();
    (runtime, node)
}

async fn eventually(what: &str, condition: impl AsyncFn() -> bool) {
    for _ in 0..200 {
        if condition().await {
            return;
        }
        sleep(Duration::from_millis(100)).await;
    }
    panic!("timed out waiting until {what}");
}

/// Set for the process that is started by the test of DATA-1.
const DATA_DIR_VARIABLE: &str = "BLCKS_TEST_DATA_DIR";

/// Uses a process of its own, because the directories checked apply to a whole process.
#[test]
fn data_1_stores_nothing_outside_of_the_data_directory() {
    let root = TempDir::new().unwrap();
    let directory = |name: &str| {
        let path = root.path().join(name);
        std::fs::create_dir(&path).unwrap();
        path
    };
    let data = directory("data");
    let others = ["work", "temporary", "home"].map(directory);
    let output = std::process::Command::new(std::env::current_exe().unwrap())
        .args(["--ignored", "--exact", "tests::data_1_workload"])
        .env(DATA_DIR_VARIABLE, &data)
        .current_dir(&others[0])
        .env("TMPDIR", &others[1])
        .env("HOME", &others[2])
        .output()
        .unwrap();
    let text = String::from_utf8_lossy(&output.stdout);
    assert!(
        output.status.success() && text.contains("1 passed"),
        "{text}"
    );

    // MODULE-3: only the directories of the modules.
    assert_eq!(names(&data), ["modules"]);
    assert_eq!(names(&data.join("modules")), ["cluster", "grocery"]);
    for other in others {
        let files: Vec<_> = std::fs::read_dir(&other).unwrap().collect();
        assert!(files.is_empty(), "{files:?}");
    }
    assert_eq!(std::fs::read_dir(root.path()).unwrap().count(), 4);
}

fn names(directory: &Path) -> Vec<String> {
    let mut names: Vec<_> = std::fs::read_dir(directory)
        .unwrap()
        .map(|entry| entry.unwrap().file_name().into_string().unwrap())
        .collect();
    names.sort();
    names
}

/// The smallest image that is accepted.
const PHOTO: &[u8] =
    b"GIF89a\x01\0\x01\0\x80\0\0\0\0\0\xFF\xFF\xFF\x2C\0\0\0\0\x01\0\x01\0\0\x02\x02\x44\x01\0;";

#[async_trait]
impl UserSettingsSource for NoSettings {
    async fn user_settings(&self, _: &str) -> Result<Settings, BoxError> {
        Ok(Settings::default())
    }
}

struct NoUsers;

#[async_trait]
impl UserDirectory for NoUsers {
    async fn find(&self, _: &str) -> Result<Option<KnownUser>, BoxError> {
        Ok(None)
    }
}

struct NoSettings;

#[async_trait]
impl SettingsSource for NoSettings {
    async fn settings(&self) -> Result<Option<Settings>, BoxError> {
        Ok(Some(Settings::default()))
    }
}

/// Everything that makes a node store something: a start, changes, a snapshot, a restart, and local
/// data.
#[tokio::test]
#[ignore = "only started by the test of DATA-1"]
async fn data_1_workload() {
    let Some(data) = std::env::var_os(DATA_DIR_VARIABLE) else {
        return;
    };
    let (runtime, node) = start(Path::new(&data)).await;
    let store = KeyValueStore::new(node.clone());
    eventually("a write succeeds", async || {
        (store.set("a".to_string(), "1".to_string()).await).is_ok()
    })
    .await;
    node.create_snapshot().await.unwrap();
    drop((store, node));
    runtime.shutdown_background();

    let (runtime, node) = start(Path::new(&data)).await;
    let store = KeyValueStore::new(node);
    eventually("the value is there again", async || {
        store.get("a".to_string()).await.unwrap().as_deref() == Some("1")
    })
    .await;

    let key = StorageKey::derive(&secret());
    let storage = GroceryStorage::open(&ControllerDataDirectory::new(&data), &[key]).unwrap();
    let openrouter = OpenRouterModule::new(NoSettings, &OpenRouterParameters::default()).unwrap();
    let grocery = GroceryModule::new(
        storage,
        NoSettings,
        Arc::new(openrouter),
        Arc::new(NoUsers),
        NoSettings,
    );
    let (progress, _steps) = Progress::new();
    grocery.pre_start(progress).await.unwrap();
    let photo = grocery.add_photo("a", PHOTO).await.unwrap().id;
    // Also makes a small copy.
    grocery.own_photo("a", photo, Some(128)).await.unwrap();
    runtime.shutdown_background();
}

/// The names of the constants in a formatted source file that belong to no type and to no test.
fn constants_of(source: &str) -> Vec<String> {
    let (mut found, mut in_type) = (Vec::new(), false);
    for line in source.lines() {
        if line.ends_with("mod tests {") {
            break;
        }
        let content = line.trim_start();
        let depth = (line.len() - content.len()) / 4;
        let words: Vec<_> = content.split([' ', '<', ':']).collect();
        if depth == 0 && !content.is_empty() {
            let is_type = words.contains(&"impl") || words.contains(&"trait");
            in_type = is_type && !content.starts_with("//");
        }
        let words = match words.as_slice() {
            [first, rest @ ..] if first.starts_with("pub") => rest,
            all => all,
        };
        // A name in capitals, so no function and no block.
        if let ["const", name, ..] = words
            && name
                .chars()
                .all(|c| c.is_ascii_uppercase() || c.is_ascii_digit() || c == '_')
            && !(in_type && depth == 1)
        {
            found.push(name.to_string());
        }
    }
    found
}

/// All source files, except for those of tests.
fn sources(directory: &Path, found: &mut Vec<PathBuf>) {
    for entry in fs::read_dir(directory).unwrap() {
        let path = entry.unwrap().path();
        let name = path.file_stem().unwrap().to_str().unwrap();
        if ["tests", "testing", "target"].contains(&name) {
            continue;
        }
        if path.is_dir() {
            sources(&path, found);
        } else if path.extension().is_some_and(|extension| extension == "rs") {
            found.push(path);
        }
    }
}

/// The source files of all crates, except for those of tests.
fn all_sources() -> Vec<PathBuf> {
    let crates = Path::new(env!("CARGO_MANIFEST_DIR")).join("..");
    let mut found = Vec::new();
    sources(&crates, &mut found);
    found
}

/// The code before the tests of a file.
fn without_tests(source: &str) -> &str {
    source.split("\nmod tests {").next().unwrap()
}

#[test]
fn code_1_all_constants_are_in_one_file_of_their_crate() {
    let example = "pub(crate) const A: u8 = 1;\nconst fn b() {}\nimpl C {\n    pub const D: u8 = 1;\n    \
                   fn e() {\n        const F: u8 = 1;\n    }\n}\nfn g() {\n    const H: u8 = 1;\n}\n\
                   mod tests {\n    const I: u8 = 1;\n}\n";
    assert_eq!(constants_of(example), ["A", "F", "H"]);

    let mut moved = 0;
    for path in all_sources() {
        let constants = constants_of(&fs::read_to_string(&path).unwrap());
        if path.ends_with("src/constants.rs") {
            moved += constants.len();
        } else {
            assert!(constants.is_empty(), "{path:?}: {constants:?}");
        }
    }
    assert!(moved > 200, "{moved}");
}

/// How often types are defined that are converted from or to another format.
fn transferred_types_of(source: &str) -> usize {
    let derives = without_tests(source).split("#[derive(").skip(1);
    let derives = derives.filter_map(|rest| rest.split(")]").next());
    derives
        .filter(|traits| {
            let mut traits = traits.split(',').map(str::trim);
            traits.any(|name| ["Serialize", "Deserialize", "JsonSchema"].contains(&name))
        })
        .count()
}

#[test]
fn code_2_all_data_transfer_types_are_in_a_model_module() {
    let example = "#[derive(Clone)]\nstruct A;\n#[derive(\n    Clone, Serialize,\n)]\nstruct B;\n\
                   #[derive(Deserialize)]\nenum C {}\nmod tests {\n    #[derive(Serialize)]\n    struct D;\n}\n";
    assert_eq!(transferred_types_of(example), 2);

    let mut in_models = 0;
    for path in all_sources() {
        let types = transferred_types_of(&fs::read_to_string(&path).unwrap());
        if path.ends_with("model.rs") {
            in_models += types;
        } else {
            assert_eq!(types, 0, "{path:?}");
        }
    }
    assert!(in_models > 50, "{in_models}");
}

/// How many settings, groups of settings and off switches are defined.
fn settings_of(source: &str) -> usize {
    let lines = without_tests(source).lines();
    lines
        .filter(|line| line.contains("static ") || line.contains("const "))
        .filter_map(|line| line.split_once(": "))
        .filter(|(_, rest)| {
            let name = rest.split(" =").next().unwrap();
            ["Setting", "EnabledSetting", "ModuleSettings"].contains(&name)
        })
        .count()
}

#[test]
fn code_3_all_settings_are_defined_in_one_file_of_their_module() {
    let example = "static A: Setting = a();\npub(crate) static B: EnabledSetting = b();\n\
                   pub const C: &'static ModuleSettings = &D;\nmod tests {\n    static E: Setting = e();\n}\n";
    assert_eq!(settings_of(example), 2);

    let mut in_settings = 0;
    for path in all_sources() {
        let settings = settings_of(&fs::read_to_string(&path).unwrap());
        if path.ends_with("src/settings.rs") {
            in_settings += settings;
        } else {
            assert_eq!(settings, 0, "{path:?}");
        }
    }
    assert!(in_settings > 20, "{in_settings}");
}
