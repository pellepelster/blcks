//! What an administrator (MODULE-6) and each user can change of a module, and how it is turned off (MODULE-8).
//! Independent of where the values are stored.

use std::collections::BTreeSet;
use std::sync::Arc;

use async_trait::async_trait;
use blcks_settings::{Setting, SettingName, SettingType, Settings};
use schemars::JsonSchema;
use serde::Serialize;

use crate::{BoxError, Module};

/// Some settings of a module, without the one that turns it off. Usually a `static`, so that the module can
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

    /// Lets the config file of a node turn the module on or off, which is not possible by default.
    #[must_use]
    pub const fn allow_in_file(mut self) -> Self {
        self.0.set_allowed_in_file();
        self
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

/// Several parts can share one source.
#[async_trait]
impl<T: SettingsSource> SettingsSource for Arc<T> {
    async fn settings(&self) -> Result<Option<Settings>, BoxError> {
        T::settings(self).await
    }

    async fn is_on(&self) -> Result<bool, BoxError> {
        T::is_on(self).await
    }
}

/// Everything that an administrator can change of a module, first the one that turns it off.
pub fn all_admin_settings(module: &(impl Module + ?Sized)) -> Vec<&'static Setting> {
    with_enabled(module.enabled_setting(), module.admin_settings())
}

/// The setting that turns off a module, and then its others.
pub fn with_enabled(
    enabled: Option<&'static EnabledSetting>,
    settings: Option<&'static ModuleSettings>,
) -> Vec<&'static Setting> {
    let settings = settings.map_or(&[][..], |described| described.settings);
    enabled
        .map(EnabledSetting::setting)
        .into_iter()
        .chain(settings.iter().copied())
        .collect()
}

/// Where a module gets the settings of its users from, and no others.
#[async_trait]
pub trait UserSettingsSource: Send + Sync + 'static {
    /// The current values of one user as this node knows them, by the account of the principal. They can
    /// change at any time, so they must not be kept.
    async fn user_settings(&self, account: &str) -> Result<Settings, BoxError>;
}

/// Several parts can share one source.
#[async_trait]
impl<T: UserSettingsSource> UserSettingsSource for Arc<T> {
    async fn user_settings(&self, account: &str) -> Result<Settings, BoxError> {
        T::user_settings(self, account).await
    }
}

/// Fails if the settings that a module describes contradict themselves.
pub fn check_descriptions(module: &(impl Module + ?Sized)) -> Result<(), BoxError> {
    if let Some(admin) = module.admin_settings() {
        admin.check()?;
    }
    let Some(own) = module.user_settings() else {
        return Ok(());
    };
    own.check()?;
    let admin = module.admin_settings();
    for setting in own.settings {
        let name = setting.name();
        if setting.is_secret() {
            return Err(format!("the user setting {name} is secret").into());
        }
        let has = |admin: &ModuleSettings| admin.settings.iter().any(|other| other.name() == name);
        if admin.is_some_and(has) {
            return Err(format!("{name} is both an admin setting and a user setting").into());
        }
    }
    Ok(())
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
        user: Option<&'static ModuleSettings>,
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

        fn admin_settings(&self) -> Option<&'static ModuleSettings> {
            Some(&SETTINGS)
        }

        fn user_settings(&self) -> Option<&'static ModuleSettings> {
            self.user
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

    #[test]
    fn settings_2_rejects_user_settings_that_do_not_fit() {
        static OWN: Setting = switch("own");
        static SECRET: Setting = Setting::new(
            "secret",
            "",
            "",
            SettingType::Text {
                default: "",
                max_length: 1,
                secret: true,
            },
        );
        static VALID: ModuleSettings = of(&[&OWN]);
        static ALL_WRONG: [(&str, ModuleSettings); 3] = [
            ("more than one setting own", of(&[&OWN, &OWN])),
            ("the user setting secret is secret", of(&[&OWN, &SECRET])),
            (
                "key is both an admin setting and a user setting",
                of(&[&KEY]),
            ),
        ];
        let check = |user| {
            check_descriptions(&TestModule {
                enabled: None,
                source: None,
                user,
            })
        };
        check(None).unwrap();
        check(Some(&VALID)).unwrap();
        for (message, settings) in &ALL_WRONG {
            let error = check(Some(settings)).unwrap_err().to_string();
            assert!(error.contains(message), "{error}");
        }
    }

    #[tokio::test]
    async fn module_8_tells_if_a_module_is_on() {
        let is_on = async |enabled, source: Option<Option<Settings>>| {
            let source = source.map(Source);
            let user = None;
            is_enabled(&TestModule {
                enabled,
                source,
                user,
            })
            .await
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
                user: None,
            };
            let settings = all_admin_settings(&module).into_iter();
            settings
                .map(|setting| setting.name().to_string())
                .collect::<Vec<_>>()
        };
        assert_eq!(names(Some(&ON)), ["enabled", "name", "key"]);
        assert_eq!(names(None), ["name", "key"]);
    }
}
