//! Holds, starts and runs all modules of a node.

use std::any::TypeId;
use std::collections::BTreeMap;
use std::future::poll_fn;
use std::pin::{Pin, pin};
use std::sync::{Arc, Mutex, Weak};
use std::task::Poll;
use std::time::Duration;

use blcks_module::{
    BoxError, Health, HealthStatus, Module, ModuleId, ModuleType, all_settings, is_enabled,
    module_key,
};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use tokio::task::JoinSet;
use tokio::time::timeout;

use crate::progress;

/// Modules that need longer to report their health are unavailable.
const HEALTH_TIMEOUT: Duration = Duration::from_secs(5);

type Running = Pin<Box<dyn Future<Output = Result<(), BoxError>> + Send>>;

/// What must be different for each module (MODULE-1, MODULE-2).
struct Identity {
    kind: TypeId,
    module_type: ModuleType,
    id: ModuleId,
}

/// All modules are kept until this is dropped, also if they ended before.
#[derive(Default)]
pub struct Registry {
    identities: Vec<Identity>,
    modules: Vec<Arc<dyn Module>>,
    /// The work of all modules that did not end yet.
    running: Vec<Running>,
    health: NodeHealth,
}

impl Registry {
    /// Prepares a module, and prints its progress if it takes some time. It is stopped when `stop`
    /// ends. Its ongoing work begins with `run`. The module is only kept if it could be started.
    pub async fn start<M: Module>(
        &mut self,
        module: M,
        stop: impl Future<Output = ()>,
    ) -> Result<Arc<M>, BoxError> {
        let name = module.name();
        self.check(&module)?;
        progress::show(name, stop, |progress| module.pre_start(progress))
            .await
            .map_err(|error| format!("could not start {name}: {error}"))?;
        self.identities.push(Identity {
            kind: TypeId::of::<M>(),
            module_type: module.module_type(),
            id: module.id(),
        });
        let module = Arc::new(module);
        // Does nothing before it is polled.
        let running = module.clone();
        self.running
            .push(Box::pin(async move { running.start().await }));
        self.modules.push(module.clone());
        self.health.add(module_key(&*module), name, module.clone());
        Ok(module)
    }

    /// All that were started so far.
    pub fn modules(&self) -> &[Arc<dyn Module>] {
        &self.modules
    }

    /// Also includes modules that are started later.
    pub fn health(&self) -> NodeHealth {
        self.health.clone()
    }

    fn check<M: Module>(&self, new: &M) -> Result<(), BoxError> {
        let wrong = |error| format!("the settings of {} are wrong: {error}", new.name());
        all_settings(new).check().map_err(wrong)?;
        if new.enabled_setting().is_some() && new.settings_source().is_none() {
            return Err(format!("{} can not be turned off", new.name()).into());
        }
        let (module_type, id) = (new.module_type(), new.id());
        for old in self
            .identities
            .iter()
            .filter(|old| old.module_type == module_type)
        {
            if old.kind != TypeId::of::<M>() {
                let error = format!(
                    "there is already a different kind of module with the type {module_type}"
                );
                return Err(error.into());
            }
            // Both would use the same directory (MODULE-4).
            if old.id == id {
                let error = format!(
                    "there is already a module {}, another one needs a different ID",
                    module_key(new)
                );
                return Err(error.into());
            }
        }
        Ok(())
    }

    /// Runs all modules until the first one ends, or `stop` does. If it is cancelled, they continue
    /// with the next call.
    pub async fn run(&mut self, stop: impl Future<Output = ()>) -> Result<(), BoxError> {
        let mut stop = pin!(stop);
        // All in the same task, so that a panic of a module also ends the program.
        poll_fn(|context| {
            for index in 0..self.running.len() {
                if let Poll::Ready(result) = self.running[index].as_mut().poll(context) {
                    drop(self.running.remove(index));
                    return Poll::Ready(result);
                }
            }
            stop.as_mut().poll(context).map(Ok)
        })
        .await
    }
}

/// Asks modules for their health (MODULE-6). Does not keep them, because a module can have this too.
#[derive(Clone, Default)]
pub struct NodeHealth(Arc<Mutex<BTreeMap<String, Entry>>>);

#[derive(Clone)]
struct Entry {
    name: &'static str,
    module: Weak<dyn Module>,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct HealthReport {
    /// The worst one of all modules.
    pub status: HealthStatus,
    /// By the key of the module, see [`module_key`].
    pub modules: BTreeMap<String, ModuleHealth>,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize, JsonSchema)]
pub struct ModuleHealth {
    pub(crate) name: String,
    /// Null if the module can not be turned off (MODULE-14).
    // Nodes with an older version do not send it.
    #[serde(default)]
    pub(crate) enabled: Option<bool>,
    #[serde(flatten)]
    pub health: Health,
}

impl NodeHealth {
    fn add<M: Module>(&self, key: String, name: &'static str, module: Arc<M>) {
        let module: Arc<dyn Module> = module;
        let module = Arc::downgrade(&module);
        let entry = Entry { name, module };
        self.0.lock().unwrap().insert(key, entry);
    }

    /// Asks all modules at the same time.
    pub async fn check(&self) -> HealthReport {
        let entries = self.0.lock().unwrap().clone();
        let mut checks = JoinSet::new();
        for (key, entry) in entries {
            checks.spawn(async move { (key, entry.check().await) });
        }
        let modules: BTreeMap<_, _> = checks.join_all().await.into_iter().collect();
        let status = modules.values().map(|module| module.health.status).max();
        HealthReport {
            // Nothing works without modules.
            status: status.unwrap_or(HealthStatus::Unavailable),
            modules,
        }
    }

    /// `None` if there is no module with this key.
    pub async fn check_module(&self, key: &str) -> Option<ModuleHealth> {
        let entry = self.0.lock().unwrap().get(key).cloned();
        Some(entry?.check().await)
    }
}

impl Entry {
    async fn check(self) -> ModuleHealth {
        let unavailable = |reason| (None, Health::new(HealthStatus::Unavailable, reason));
        let (enabled, health) = match self.module.upgrade() {
            Some(module) => timeout(HEALTH_TIMEOUT, check(&*module))
                .await
                .unwrap_or_else(|_| unavailable("it did not report its health in time")),
            None => unavailable("it does not exist anymore"),
        };
        ModuleHealth {
            name: self.name.to_string(),
            enabled,
            health,
        }
    }
}

/// Whether the module is turned on, and its health. One that is off is not asked for it (MODULE-14).
async fn check(module: &dyn Module) -> (Option<bool>, Health) {
    match is_enabled(module).await {
        Ok(Some(false)) => (Some(false), Health::new(HealthStatus::Healthy, ())),
        Ok(enabled) => (enabled, module.health().await),
        Err(_) => {
            let reason = "its settings can not be read";
            (None, Health::new(HealthStatus::Degraded, reason))
        }
    }
}

#[cfg(test)]
mod tests {
    use std::future::{pending, ready};
    use std::sync::Mutex;
    use std::time::Duration;

    use async_trait::async_trait;
    use blcks_module::Progress;
    use blcks_settings::{
        AllSettings, EnabledSetting, ModuleSettings, Setting, SettingType, SettingValues,
        SettingsSource,
    };
    use schemars::{Schema, SchemaGenerator};
    use tokio::time::timeout;

    use super::*;

    type Events = Arc<Mutex<Vec<String>>>;

    #[derive(Clone, Copy, PartialEq)]
    enum Behavior {
        Runs,
        Ends,
        Fails,
        Panics,
        FailsToStart,
        WaitsForStop,
        Reports(HealthStatus),
        NeverReports,
        HasWrongSettings,
        IsOff,
        IsOn,
        HasNoSource,
        HasDamagedSettings,
    }
    use Behavior::*;

    static SWITCHED: AllSettings = AllSettings {
        enabled: Some(&EnabledSetting::new("", "", true)),
        settings: None,
    };

    #[async_trait]
    impl SettingsSource for Behavior {
        async fn values(&self) -> Result<Option<SettingValues>, BoxError> {
            match self {
                HasDamagedSettings => Err("private".into()),
                IsOff => Ok(None),
                _ => SettingValues::from_stored(SWITCHED, None).map(Some),
            }
        }
    }

    struct TestModule {
        name: &'static str,
        behavior: Behavior,
        events: Events,
    }

    #[async_trait]
    impl Module for TestModule {
        fn module_type(&self) -> ModuleType {
            ModuleType::new(self.name.split('.').next().unwrap())
        }

        fn id(&self) -> ModuleId {
            let id = self.name.split_once('.').map(|(_, id)| ModuleId::new(id));
            id.unwrap_or(ModuleId::DEFAULT)
        }

        fn name(&self) -> &'static str {
            self.name
        }

        async fn pre_start(&self, progress: Progress) -> Result<(), BoxError> {
            self.events
                .lock()
                .unwrap()
                .push(format!("pre_start {}", self.name));
            match self.behavior {
                FailsToStart => Err("broken".into()),
                WaitsForStop => loop {
                    progress.report("waiting", 0, None)?;
                    tokio::time::sleep(Duration::from_millis(1)).await;
                },
                _ => Ok(()),
            }
        }

        async fn health(&self) -> Health {
            match self.behavior {
                Reports(status) => Health::new(status, self.name),
                IsOff => Health::new(HealthStatus::Unavailable, "asked"),
                NeverReports => pending().await,
                _ => Health::new(HealthStatus::Healthy, ()),
            }
        }

        fn details_schema(&self, generator: &mut SchemaGenerator) -> Schema {
            generator.subschema_for::<String>()
        }

        fn settings(&self) -> Option<&'static ModuleSettings> {
            static SWITCH: Setting =
                Setting::new("a", "", "", SettingType::Switch { default: true });
            static WRONG: ModuleSettings = ModuleSettings {
                description: "",
                settings: &[&SWITCH, &SWITCH],
            };
            (self.behavior == HasWrongSettings).then_some(&WRONG)
        }

        fn enabled_setting(&self) -> Option<&'static EnabledSetting> {
            match self.behavior {
                IsOff | IsOn | HasNoSource | HasDamagedSettings => SWITCHED.enabled,
                _ => None,
            }
        }

        fn settings_source(&self) -> Option<&dyn SettingsSource> {
            match self.behavior {
                IsOff | IsOn | HasDamagedSettings => Some(&self.behavior),
                _ => None,
            }
        }

        async fn start(self: Arc<Self>) -> Result<(), BoxError> {
            self.events
                .lock()
                .unwrap()
                .push(format!("start {}", self.name));
            match self.behavior {
                Ends => Ok(()),
                Fails => Err("broken".into()),
                Panics => panic!("panicked"),
                _ => pending().await,
            }
        }
    }

    async fn started(modules: &[(&'static str, Behavior)]) -> (Registry, Events) {
        let events = Events::default();
        let mut registry = Registry::default();
        for (name, behavior) in modules.iter().copied() {
            let events = events.clone();
            let module = TestModule {
                name,
                behavior,
                events,
            };
            registry.start(module, pending()).await.unwrap();
        }
        (registry, events)
    }

    async fn run(registry: &mut Registry, stop: impl Future<Output = ()>) -> Result<(), BoxError> {
        timeout(Duration::from_secs(10), registry.run(stop))
            .await
            .expect("it did not end")
    }

    #[tokio::test]
    async fn runs_modules_once_all_are_started() {
        let (mut registry, events) = started(&[("a", Runs), ("b", Runs)]).await;
        tokio::time::sleep(Duration::from_millis(10)).await;
        assert_eq!(*events.lock().unwrap(), ["pre_start a", "pre_start b"]);
        run(&mut registry, ready(())).await.unwrap();
        assert_eq!(
            *events.lock().unwrap(),
            ["pre_start a", "pre_start b", "start a", "start b"]
        );
    }

    #[tokio::test]
    async fn module_12_does_not_start_with_wrong_settings() {
        let module = TestModule {
            name: "a",
            behavior: HasWrongSettings,
            events: Events::default(),
        };
        let error = Registry::default().start(module, pending()).await.err();
        let error = error.unwrap().to_string();
        assert!(error.contains("more than one setting a"), "{error}");
    }

    #[tokio::test]
    async fn continues_if_it_was_cancelled() {
        let (mut registry, events) = started(&[("a", Runs)]).await;
        let cancelled = timeout(Duration::from_millis(10), registry.run(pending())).await;
        assert!(cancelled.is_err());
        run(&mut registry, ready(())).await.unwrap();
        // Not run a second time.
        assert_eq!(*events.lock().unwrap(), ["pre_start a", "start a"]);
    }

    #[tokio::test]
    async fn module_2_modules_of_the_same_type_have_unique_ids() {
        let (mut registry, events) = started(&[("a", Runs), ("a.x", Runs), ("b.x", Runs)]).await;
        for (name, key) in [
            ("a", "a"),
            ("a.default", "a"),
            ("a.x", "a.x"),
            ("b.x", "b.x"),
        ] {
            let module = TestModule {
                name,
                behavior: Runs,
                events: events.clone(),
            };
            let error = registry.start(module, pending()).await.err().unwrap();
            let message = format!("already a module {key},");
            assert!(error.to_string().contains(&message), "{error}");
        }
        // The rejected ones were not started.
        let expected = ["pre_start a", "pre_start a.x", "pre_start b.x"];
        assert_eq!(*events.lock().unwrap(), expected);
        let health = registry.health();
        let modules = health.check().await.modules;
        assert!(modules.into_keys().eq(["a", "a.x", "b.x"]));
        assert_eq!(health.check_module("a.x").await.unwrap().name, "a.x");
        assert!(health.check_module("b").await.is_none());
    }

    #[tokio::test]
    async fn module_1_different_kinds_never_have_the_same_type() {
        struct Other(ModuleId, Events);

        #[async_trait]
        impl Module for Other {
            fn module_type(&self) -> ModuleType {
                ModuleType::new("a")
            }

            fn id(&self) -> ModuleId {
                self.0
            }

            fn name(&self) -> &'static str {
                "other"
            }

            async fn pre_start(&self, _progress: Progress) -> Result<(), BoxError> {
                self.1.lock().unwrap().push("pre_start other".to_string());
                Ok(())
            }

            async fn health(&self) -> Health {
                Health::new(HealthStatus::Healthy, ())
            }

            fn details_schema(&self, generator: &mut SchemaGenerator) -> Schema {
                generator.subschema_for::<()>()
            }
        }

        let (mut registry, events) = started(&[("a", Runs)]).await;
        // A different ID does not help.
        for id in [ModuleId::DEFAULT, ModuleId::new("x")] {
            let started = registry.start(Other(id, events.clone()), pending()).await;
            let error = started.err().unwrap().to_string();
            let message = "already a different kind of module with the type a";
            assert!(error.contains(message), "{error}");
        }
        assert_eq!(*events.lock().unwrap(), ["pre_start a"]);
        // The first one was not replaced.
        let health = registry.health().check_module("a").await.unwrap();
        assert_eq!(health.name, "a");
    }

    #[tokio::test]
    async fn ends_with_the_first_module() {
        let (mut registry, _) = started(&[("a", Runs), ("b", Ends)]).await;
        run(&mut registry, pending()).await.unwrap();
        let (mut registry, _) = started(&[("a", Runs), ("b", Fails)]).await;
        let error = run(&mut registry, pending()).await.unwrap_err();
        assert_eq!(error.to_string(), "broken");
    }

    #[tokio::test]
    #[should_panic(expected = "panicked")]
    async fn a_panic_of_a_module_is_not_caught() {
        let (mut registry, _) = started(&[("a", Runs), ("b", Panics)]).await;
        let _ = run(&mut registry, pending()).await;
    }

    #[tokio::test]
    async fn does_not_keep_a_module_that_could_not_be_started() {
        for (behavior, message) in [
            (FailsToStart, "could not start a: broken"),
            (WaitsForStop, "could not start a: it was stopped"),
        ] {
            let mut registry = Registry::default();
            let events = Events::default();
            let module = TestModule {
                name: "a",
                behavior,
                events: events.clone(),
            };
            // Only stopped if it would wait otherwise.
            let stop = async {
                if behavior != WaitsForStop {
                    pending().await
                }
            };
            let start = registry.start(module, stop);
            let started = timeout(Duration::from_secs(10), start).await.unwrap();
            assert_eq!(started.err().unwrap().to_string(), message);
            run(&mut registry, ready(())).await.unwrap();
            assert_eq!(*events.lock().unwrap(), ["pre_start a"]);
        }
    }

    #[tokio::test(start_paused = true)]
    async fn module_6_reports_the_health_of_all_modules() {
        use HealthStatus::*;
        let (registry, _) = started(&[("a", Reports(Healthy)), ("b", Reports(Degraded))]).await;
        let original = registry.health().check().await;
        let report = serde_json::to_value(&original).unwrap();
        let expected = serde_json::json!({
            "status": "degraded",
            "modules": {
                "a": { "name": "a", "enabled": null, "status": "healthy", "details": "a" },
                "b": { "name": "b", "enabled": null, "status": "degraded", "details": "b" },
            },
        });
        assert_eq!(report, expected);
        // Other nodes get it as JSON.
        let received: HealthReport = serde_json::from_value(report).unwrap();
        assert_eq!(received, original);

        // From a node with an older version.
        let old = serde_json::json!({ "name": "a", "status": "healthy", "details": null });
        let old: ModuleHealth = serde_json::from_value(old).unwrap();
        assert_eq!(old.enabled, None);

        // From a node with an older version.
        let old = serde_json::json!({ "name": "a", "status": "healthy", "details": null });
        let old: ModuleHealth = serde_json::from_value(old).unwrap();
        assert_eq!(old.enabled, None);

        // All are asked at the same time.
        let modules = [
            ("a", Reports(Healthy)),
            ("b", NeverReports),
            ("c", NeverReports),
        ];
        let (registry, _) = started(&modules).await;
        let health = registry.health();
        let report = timeout(HEALTH_TIMEOUT * 3 / 2, health.check())
            .await
            .unwrap();
        assert_eq!(report.status, Unavailable);
        assert_eq!(report.modules["a"].health.status, Healthy);
        assert_eq!(report.modules["b"].health.status, Unavailable);

        assert!(health.check_module("d").await.is_none());
        let module = health.check_module("a").await.unwrap();
        assert_eq!(module.health.status, Healthy);
    }

    #[tokio::test]
    async fn the_health_does_not_keep_modules() {
        let mut registry = Registry::default();
        // Taken before the module is started, like the API does.
        let health = registry.health();
        let module = TestModule {
            name: "a",
            behavior: Runs,
            events: Events::default(),
        };
        let module = Arc::downgrade(&registry.start(module, pending()).await.unwrap());
        assert_eq!(health.check().await.status, HealthStatus::Healthy);
        drop(registry);
        assert_eq!(module.strong_count(), 0);
        assert_eq!(health.check().await.status, HealthStatus::Unavailable);
    }

    #[tokio::test]
    async fn module_14_a_module_that_is_off_is_healthy_and_not_asked() {
        use HealthStatus::*;
        let modules = [("a", IsOff), ("b", IsOn), ("c", HasDamagedSettings)];
        let (registry, _) = started(&modules).await;
        let report = registry.health().check().await;
        let health = |name: &str| {
            let module = &report.modules[name];
            (module.enabled, module.health.clone())
        };
        assert_eq!(health("a"), (Some(false), Health::new(Healthy, ())));
        assert_eq!(health("b"), (Some(true), Health::new(Healthy, ())));
        // Without the error, which could contain a value.
        let expected = Health::new(Degraded, "its settings can not be read");
        assert_eq!(health("c"), (None, expected));

        let module = TestModule {
            name: "a",
            behavior: HasNoSource,
            events: Events::default(),
        };
        let error = Registry::default().start(module, pending()).await.err();
        assert_eq!(error.unwrap().to_string(), "a can not be turned off");
    }
}
