//! The admin settings of modules that the config file has values for (SETTINGS-3).

use blcks_module::ModuleId;
use blcks_module_acme::AcmeModule;
use blcks_module_grocery::GroceryModule;
use blcks_module_openrouter::OpenRouterModule;
use blcks_module_settings::{KnownModule, SettingsFromFile, SettingsTree};

/// Fails with everything that is wrong, without the values. Checked before anything is started, so it also
/// knows modules that this node does not have.
pub(super) fn settings_from_file(tree: &SettingsTree) -> Result<SettingsFromFile, Vec<String>> {
    let id = ModuleId::DEFAULT;
    let known = [
        KnownModule {
            module_type: AcmeModule::TYPE,
            id,
            enabled: Some(AcmeModule::ENABLED),
            settings: Some(AcmeModule::SETTINGS),
        },
        KnownModule {
            module_type: GroceryModule::TYPE,
            id,
            enabled: Some(GroceryModule::ENABLED),
            settings: None,
        },
        KnownModule {
            module_type: OpenRouterModule::TYPE,
            id,
            enabled: Some(OpenRouterModule::ENABLED),
            settings: Some(OpenRouterModule::SETTINGS),
        },
    ];
    SettingsFromFile::new(tree, &known)
}

#[cfg(test)]
mod tests {
    use serde_json::json;

    use super::*;

    #[test]
    fn settings_3_only_https_can_be_set_from_the_file() {
        let read = |tree| settings_from_file(&serde_json::from_value(tree).unwrap());
        let all = json!({
            "enabled": true,
            "domain": "blcks.example.org",
            "email": "admin@example.org",
            "accept-terms": true,
            "test-server": true,
        });
        assert!(read(json!({ "acme": { "default": all } })).is_ok());
        for (module, name, value) in [
            ("grocery", "enabled", json!(true)),
            ("openrouter", "enabled", json!(true)),
            ("openrouter", "api-key", json!("key")),
        ] {
            let problems = read(json!({ module: { "default": { name: value } } })).err();
            let [problem] = &problems.unwrap()[..] else {
                panic!("{module} {name}")
            };
            assert!(
                problem.contains("only be changed in the console"),
                "{problem}"
            );
        }
    }
}
