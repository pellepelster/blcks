//! What an administrator can change of a module (MODULE-6), and how it is turned off (MODULE-8).
//! Independent of where the values are stored.

use std::collections::BTreeSet;

use async_trait::async_trait;
use blcks_settings::{Setting, SettingName, SettingType, Settings};
use schemars::JsonSchema;
use serde::Serialize;

use crate::{BoxError, Module};

/// The settings of a module, without the one that turns it off. Usually a `static`, so that the module can
/// use its settings to read their values.
#[derive(Debug)]
pub struct ModuleSettings {
    /// Shown above the settings.
    pub description: &'static str,
    /// In the order in which they are shown.
    pub settings: &'static [&'static Setting],
}

impl ModuleSettings {
    /// Fails if the description contradicts itself.
    pub fn check(&self) -> Result<(), BoxError> {
        // Only the one that turns off the module has this name (MODULE-8).
        let enabled = EnabledSetting::NAME;
        let mut names = BTreeSet::from([&enabled]);
        for setting in self.settings {
            let name = setting.name();
            if !names.insert(name) {
                return Err(format!("there is more than one setting {name}").into());
            }
            setting.check()?;
        }
        Ok(())
    }
}

/// Turns the whole module on or off (MODULE-8).
#[derive(Debug, Serialize, JsonSchema)]
#[serde(transparent)]
pub struct EnabledSetting(Setting);

impl EnabledSetting {
    /// The same for all modules. It is an individual setting (SETTINGS-1).
    pub const NAME: SettingName = SettingName::new("enabled");

    pub const fn new(label: &'static str, description: &'static str, default: bool) -> Self {
        let setting_type = SettingType::Switch { default };
        Self(Setting::new("enabled", label, description, setting_type))
    }

    /// Whether the module is turned on.
    pub fn is_on(&self, settings: &Settings) -> bool {
        settings.switch(&self.0)
    }

    pub fn setting(&self) -> &Setting {
        &self.0
    }
}

/// Where a module gets its own settings from, and no others (MODULE-6).
#[async_trait]
pub trait SettingsSource: Send + Sync + 'static {
    /// The current values as this node knows them. They can change at any time, so they must not be kept.
    /// `None` while the module is turned off (MODULE-8).
    async fn settings(&self) -> Result<Option<Settings>, BoxError>;

    /// Whether the module is turned on.
    async fn is_on(&self) -> Result<bool, BoxError> {
        Ok(self.settings().await?.is_some())
    }
}

/// Everything that can be changed of a module, first the one that turns it off.
pub fn all_settings(module: &(impl Module + ?Sized)) -> Vec<&'static Setting> {
    let enabled = module.enabled_setting().map(EnabledSetting::setting);
    let settings = module
        .settings()
        .map_or(&[][..], |described| described.settings);
    enabled
        .into_iter()
        .chain(settings.iter().copied())
        .collect()
}

/// Whether a module is turned on, as this node knows it (MODULE-8). `None` if it can not be turned off.
pub async fn is_enabled(module: &(impl Module + ?Sized)) -> Result<Option<bool>, BoxError> {
    if module.enabled_setting().is_none() {
        return Ok(None);
    }
    let source = module.settings_source();
    let source = source.ok_or("the module does not know its settings")?;
    Ok(Some(source.is_on().await?))
}

#[cfg(test)]
mod tests {
    use std::panic::catch_unwind;

    use schemars::{Schema, SchemaGenerator};

    use super::*;
    use crate::{Health, ModuleType};

    static KEY: Setting = switch("key");
    static NAME: Setting = switch("name");
    static ON: EnabledSetting = EnabledSetting::new("", "", true);
    static SETTINGS: ModuleSettings = of(&[&NAME, &KEY]);

    const fn switch(name: &'static str) -> Setting {
        Setting::new(name, "", "", SettingType::Switch { default: false })
    }

    const fn of(settings: &'static [&'static Setting]) -> ModuleSettings {
        ModuleSettings {
            description: "",
            settings,
        }
    }

    struct Source(Option<Settings>);

    #[async_trait]
    impl SettingsSource for Source {
        async fn settings(&self) -> Result<Option<Settings>, BoxError> {
            Ok(self.0.clone())
        }
    }

    struct TestModule {
        enabled: Option<&'static EnabledSetting>,
        source: Option<Source>,
    }

    #[async_trait]
    impl Module for TestModule {
        fn module_type(&self) -> ModuleType {
            ModuleType::new("test")
        }

        fn name(&self) -> &'static str {
            "test"
        }

        async fn health(&self) -> Health {
            unreachable!()
        }

        fn details_schema(&self, _: &mut SchemaGenerator) -> Schema {
            unreachable!()
        }

        fn settings(&self) -> Option<&'static ModuleSettings> {
            Some(&SETTINGS)
        }

        fn enabled_setting(&self) -> Option<&'static EnabledSetting> {
            self.enabled
        }

        fn settings_source(&self) -> Option<&dyn SettingsSource> {
            self.source.as_ref().map(|source| source as _)
        }
    }

    #[test]
    fn module_6_module_8_rejects_wrong_descriptions() {
        static WRONG: Setting = Setting::new(
            "wrong",
            "",
            "",
            SettingType::Text {
                default: "ab",
                max_length: 1,
                secret: false,
            },
        );
        static OTHER: Setting = switch("enabled");
        static ALL_WRONG: [(&str, ModuleSettings); 3] = [
            ("more than one setting key", of(&[&KEY, &NAME, &KEY])),
            // Only the off switch has this name.
            ("more than one setting enabled", of(&[&OTHER])),
            ("the setting wrong is not valid", of(&[&KEY, &WRONG])),
        ];
        SETTINGS.check().unwrap();
        for (message, settings) in &ALL_WRONG {
            let error = settings.check().unwrap_err().to_string();
            assert!(error.contains(message), "{error}");
        }
        assert!(catch_unwind(|| switch("api_key")).is_err());
    }

    #[tokio::test]
    async fn module_8_tells_if_a_module_is_on() {
        let is_on = async |enabled, source: Option<Option<Settings>>| {
            let source = source.map(Source);
            is_enabled(&TestModule { enabled, source }).await
        };
        let (on, off) = (Some(Some(Settings::default())), Some(None));
        assert_eq!(is_on(Some(&ON), on).await.unwrap(), Some(true));
        assert_eq!(is_on(Some(&ON), off.clone()).await.unwrap(), Some(false));
        // Always on, whatever its source says.
        assert_eq!(is_on(None, off).await.unwrap(), None);
        assert!(is_on(Some(&ON), None).await.is_err());
    }

    #[test]
    fn module_8_the_off_switch_is_the_first_setting() {
        let names = |enabled| {
            let module = TestModule {
                enabled,
                source: None,
            };
            let settings = all_settings(&module).into_iter();
            settings
                .map(|setting| setting.name().to_string())
                .collect::<Vec<_>>()
        };
        assert_eq!(names(Some(&ON)), ["enabled", "name", "key"]);
        assert_eq!(names(None), ["name", "key"]);
    }
}
