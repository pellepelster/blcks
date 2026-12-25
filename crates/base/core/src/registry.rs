//! Holds, starts and runs all modules of a node.

use std::collections::BTreeMap;
use std::future::poll_fn;
use std::pin::{Pin, pin};
use std::sync::{Arc, Mutex, Weak};
use std::task::Poll;
use std::time::Duration;

use blcks_module_api::{BoxError, Health, HealthStatus, Module, ModuleId};
use serde::{Deserialize, Serialize};
use tokio::task::JoinSet;
use tokio::time::timeout;

use crate::progress;

/// Modules that need longer to report their health are unavailable.
const HEALTH_TIMEOUT: Duration = Duration::from_secs(5);

type Running = Pin<Box<dyn Future<Output = Result<(), BoxError>> + Send>>;

/// Allows to have different modules in one list.
trait AnyModule: Send + Sync {
    fn health_boxed(self: Arc<Self>) -> Pin<Box<dyn Future<Output = Health> + Send>>;
}

impl<M: Module> AnyModule for M {
    fn health_boxed(self: Arc<Self>) -> Pin<Box<dyn Future<Output = Health> + Send>> {
        Box::pin(async move { self.health().await })
    }
}

/// All modules are kept until this is dropped, also if they ended before.
#[derive(Default)]
pub struct Registry {
    ids: Vec<ModuleId>,
    modules: Vec<Arc<dyn AnyModule>>,
    /// The work of all modules that did not end yet.
    running: Vec<Running>,
    health: NodeHealth,
}

impl Registry {
    pub fn new() -> Self {
        Self::default()
    }

    /// Prepares a module, and prints its progress if it takes some time. It is stopped when `stop`
    /// ends. Its ongoing work begins with `run`. The module is only kept if it could be started.
    pub async fn start<M: Module>(
        &mut self,
        module: M,
        stop: impl Future<Output = ()>,
    ) -> Result<Arc<M>, BoxError> {
        let name = module.name();
        self.check(module.id())?;
        progress::show(name, stop, |progress| module.pre_start(progress))
            .await
            .map_err(|error| format!("could not start {name}: {error}"))?;
        self.ids.push(module.id());
        let module = Arc::new(module);
        // Does nothing before it is polled.
        let running = module.clone();
        self.running
            .push(Box::pin(async move { running.start().await }));
        self.modules.push(module.clone());
        self.health.add(module.id(), name, module.clone());
        Ok(module)
    }

    /// Also includes modules that are started later.
    pub fn health(&self) -> NodeHealth {
        self.health.clone()
    }

    /// Two instances with the same ID would use the same directory (MODULE-1, MODULE-4).
    fn check(&self, id: ModuleId) -> Result<(), BoxError> {
        if self.ids.contains(&id) {
            return Err(format!("there is already a module with the ID {id}").into());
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
pub struct NodeHealth(Arc<Mutex<BTreeMap<&'static str, Entry>>>);

#[derive(Clone)]
struct Entry {
    name: &'static str,
    module: Weak<dyn AnyModule>,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct HealthReport {
    /// The worst one of all modules.
    pub status: HealthStatus,
    /// By the ID of the module.
    pub modules: BTreeMap<String, ModuleHealth>,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct ModuleHealth {
    pub name: String,
    #[serde(flatten)]
    pub health: Health,
}

impl NodeHealth {
    fn add<M: Module>(&self, id: ModuleId, name: &'static str, module: Arc<M>) {
        let module: Arc<dyn AnyModule> = module;
        let module = Arc::downgrade(&module);
        let entry = Entry { name, module };
        self.0.lock().unwrap().insert(id.as_str(), entry);
    }

    /// Asks all modules at the same time.
    pub async fn check(&self) -> HealthReport {
        let entries = self.0.lock().unwrap().clone();
        let mut checks = JoinSet::new();
        for (id, entry) in entries {
            checks.spawn(async move { (id.to_string(), entry.check().await) });
        }
        let modules: BTreeMap<_, _> = checks.join_all().await.into_iter().collect();
        let status = modules.values().map(|module| module.health.status).max();
        HealthReport {
            // Nothing works without modules.
            status: status.unwrap_or(HealthStatus::Unavailable),
            modules,
        }
    }

    /// `None` if there is no module with this ID.
    pub async fn check_module(&self, id: &str) -> Option<ModuleHealth> {
        let entry = self.0.lock().unwrap().get(id).cloned();
        Some(entry?.check().await)
    }
}

impl Entry {
    async fn check(self) -> ModuleHealth {
        let unavailable = |reason| Health::new(HealthStatus::Unavailable, reason);
        let health = match self.module.upgrade() {
            Some(module) => timeout(HEALTH_TIMEOUT, module.health_boxed())
                .await
                .unwrap_or_else(|_| unavailable("it did not report its health in time")),
            None => unavailable("it does not exist anymore"),
        };
        ModuleHealth {
            name: self.name.to_string(),
            health,
        }
    }
}

#[cfg(test)]
mod tests {
    use std::future::{pending, ready};
    use std::sync::Mutex;
    use std::time::Duration;

    use blcks_module_api::Progress;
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
    }
    use Behavior::*;

    struct TestModule {
        name: &'static str,
        behavior: Behavior,
        events: Events,
    }

    impl Module for TestModule {
        fn id(&self) -> ModuleId {
            ModuleId::new(self.name)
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
                NeverReports => pending().await,
                _ => Health::new(HealthStatus::Healthy, ()),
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
        let mut registry = Registry::new();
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
    async fn continues_if_it_was_cancelled() {
        let (mut registry, events) = started(&[("a", Runs)]).await;
        let cancelled = timeout(Duration::from_millis(10), registry.run(pending())).await;
        assert!(cancelled.is_err());
        run(&mut registry, ready(())).await.unwrap();
        // Not run a second time.
        assert_eq!(*events.lock().unwrap(), ["pre_start a", "start a"]);
    }

    #[tokio::test]
    async fn module_1_each_instance_has_a_unique_id() {
        // Two instances of the same module.
        let (mut registry, events) = started(&[("a", Runs), ("b", Runs)]).await;
        let module = TestModule {
            name: "a",
            behavior: Runs,
            events: events.clone(),
        };
        let error = registry.start(module, pending()).await.err().unwrap();
        let message = "already a module with the ID a";
        assert!(error.to_string().contains(message), "{error}");
        // The rejected one was not started.
        assert_eq!(*events.lock().unwrap(), ["pre_start a", "pre_start b"]);
        let health = registry.health().check().await;
        assert!(health.modules.into_keys().eq(["a", "b"]));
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
            let mut registry = Registry::new();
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
                "a": { "name": "a", "status": "healthy", "details": "a" },
                "b": { "name": "b", "status": "degraded", "details": "b" },
            },
        });
        assert_eq!(report, expected);
        // Other nodes get it as JSON.
        let received: HealthReport = serde_json::from_value(report).unwrap();
        assert_eq!(received, original);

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
        let mut registry = Registry::new();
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
}
