//! Values of admin settings from the config file of this node. They have the same path as in the store, with
//! dots: `modules.acme.default.domain` is the setting `domain` at `modules/acme/default`
//! (SETTINGS-3).

use std::collections::BTreeMap;

use blcks_module::{EnabledSetting, ModuleId, ModuleSettings, ModuleType};
use blcks_module_cluster::keys::key_of;
use blcks_settings::{Setting, SettingChanges};
use serde_json::{Map, Value};

/// The values below `modules`, by the type and the ID of the module, and the name of the setting.
pub type SettingsTree = BTreeMap<String, BTreeMap<String, Map<String, Value>>>;

/// What the config file can have settings for.
pub struct KnownModule {
    pub module_type: ModuleType,
    pub id: ModuleId,
    pub enabled: Option<&'static EnabledSetting>,
    pub settings: Option<&'static ModuleSettings>,
}

/// The valid values of all modules, by the keys of the modules in the store.
#[derive(Clone, Default)]
pub struct SettingsFromFile(BTreeMap<String, SettingChanges>);

impl SettingsFromFile {
    /// Fails with everything that is wrong. The messages contain neither values nor unknown names, because
    /// these could be a secret at the wrong place.
    pub fn new(tree: &SettingsTree, known: &[KnownModule]) -> Result<Self, Vec<String>> {
        let mut all = BTreeMap::new();
        let mut problems = Vec::new();
        for (module_type, ids) in tree {
            let of_type: Vec<_> = (known.iter())
                .filter(|module| module.module_type.to_string() == *module_type)
                .collect();
            if of_type.is_empty() {
                problems.push("`modules`: there is an unknown type of a module".to_string());
                continue;
            }
            for (id, values) in ids {
                let Some(module) = of_type.iter().find(|module| module.id.to_string() == *id)
                else {
                    problems.push(format!(
                        "`modules.{module_type}`: there is an unknown ID of a module"
                    ));
                    continue;
                };
                let path = format!("modules.{module_type}.{id}");
                let changes = module.accept(&path, values, &mut problems);
                all.insert(key_of(module.module_type, module.id), changes);
            }
        }
        if problems.is_empty() {
            Ok(Self(all))
        } else {
            Err(problems)
        }
    }

    pub(crate) fn of(&self, module_type: ModuleType, id: ModuleId) -> SettingChanges {
        let changes = self.0.get(&key_of(module_type, id));
        changes.cloned().unwrap_or_default()
    }
}

impl KnownModule {
    fn setting(&self, name: &str) -> Option<&'static Setting> {
        let enabled = self.enabled.map(EnabledSetting::setting);
        let others = self.settings.map_or(&[][..], |settings| settings.settings);
        let mut all = enabled.into_iter().chain(others.iter().copied());
        all.find(|setting| setting.name().as_str() == name)
    }

    fn accept(
        &self,
        path: &str,
        values: &Map<String, Value>,
        problems: &mut Vec<String>,
    ) -> SettingChanges {
        let mut changes = SettingChanges::new();
        for (name, value) in values {
            let Some(setting) = self.setting(name) else {
                problems.push(format!("`{path}`: there is an unknown setting"));
                continue;
            };
            if !setting.is_allowed_in_file() {
                problems.push(format!(
                    "`{path}.{name}`: this setting can only be changed in the console"
                ));
                continue;
            }
            match setting.change(value) {
                Ok(value) => {
                    changes.insert(setting.name().clone(), value);
                }
                Err(problem) => problems.push(format!("`{path}.{name}`: {problem}")),
            }
        }
        changes
    }
}

#[cfg(test)]
mod tests {
    use blcks_settings::SettingType;
    use serde_json::json;

    use super::*;

    const TYPE: ModuleType = ModuleType::new("first");
    static ON: EnabledSetting = EnabledSetting::new("On", "", false).allow_in_file();
    static KEY: Setting = text("key").allow_in_file();
    static OTHER: Setting = text("other");
    static SETTINGS: ModuleSettings = ModuleSettings {
        description: "",
        settings: &[&KEY, &OTHER],
    };

    const fn text(name: &'static str) -> Setting {
        let setting_type = SettingType::Text {
            default: "",
            max_length: 10,
            secret: true,
        };
        Setting::new(name, "", "", setting_type)
    }

    fn read(tree: Value) -> Result<SettingsFromFile, Vec<String>> {
        let known = KnownModule {
            module_type: TYPE,
            id: ModuleId::DEFAULT,
            enabled: Some(&ON),
            settings: Some(&SETTINGS),
        };
        SettingsFromFile::new(&serde_json::from_value(tree).unwrap(), &[known])
    }

    #[test]
    fn settings_3_has_the_path_of_the_key_in_the_store() {
        let tree = json!({ "first": { "default": { "enabled": false, "key": " k " } } });
        let settings = read(tree).ok().unwrap();
        let expected = [
            // Not the same as no value, because it replaces the stored one.
            (EnabledSetting::NAME, None),
            (KEY.name().clone(), Some(json!("k"))),
        ];
        let own = settings.of(TYPE, ModuleId::DEFAULT);
        assert_eq!(own, SettingChanges::from(expected));
        assert!(settings.of(TYPE, ModuleId::new("other")).is_empty());
        let other = ModuleType::new("second");
        assert!(settings.of(other, ModuleId::DEFAULT).is_empty());
        assert!(read(json!({})).is_ok());
    }

    #[test]
    fn settings_3_tells_all_problems_without_the_content() {
        const SECRET: &str = "a-secret-that-must-not-be-shown";
        let tree = json!({
            "first": {
                "default": { "enabled": SECRET, "key": SECRET, "other": SECRET, SECRET: 1 },
                SECRET: {},
            },
            SECRET: {},
        });
        let mut problems = read(tree).err().unwrap();
        problems.sort();
        let expected = [
            "`modules.first.default.enabled`: it has to be true or false",
            "`modules.first.default.key`: it can have at most 10 characters",
            "`modules.first.default.other`: this setting can only be changed in the console",
            "`modules.first.default`: there is an unknown setting",
            "`modules.first`: there is an unknown ID of a module",
            "`modules`: there is an unknown type of a module",
        ];
        assert_eq!(problems, expected);
    }
}
