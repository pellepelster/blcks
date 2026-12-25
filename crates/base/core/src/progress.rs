//! Prints the progress of work that takes some time.

use std::pin::pin;
use std::time::Duration;

use blcks_module_api::{Progress, Step};
use tokio::time::{Instant, MissedTickBehavior, interval_at};

/// How often the progress is printed. Nothing is printed for work that takes less time.
const INTERVAL: Duration = Duration::from_secs(2);

/// Prints the progress of the work until it ends. If it should stop, this still waits until the work
/// has reached a point where that is possible.
pub async fn show<F: Future>(
    name: &str,
    stop: impl Future<Output = ()>,
    work: impl FnOnce(Progress) -> F,
) -> F::Output {
    watch(INTERVAL, stop, work, |step| println!("{name}: {step}")).await
}

async fn watch<F: Future>(
    interval: Duration,
    stop: impl Future<Output = ()>,
    work: impl FnOnce(Progress) -> F,
    mut print: impl FnMut(&Step),
) -> F::Output {
    let (progress, steps) = Progress::new();
    let mut work = pin!(work(progress));
    let mut stop = pin!(stop);
    let mut interval = interval_at(Instant::now() + interval, interval);
    interval.set_missed_tick_behavior(MissedTickBehavior::Delay);
    loop {
        tokio::select! {
            result = &mut work => return result,
            () = &mut stop => break,
            _ = interval.tick() => print(&steps.borrow()),
        }
    }
    drop(steps);
    work.await
}

#[cfg(test)]
mod tests {
    use std::future::pending;

    use blcks_module_api::Stopped;
    use tokio::time::sleep;

    use super::*;

    const SHORT: Duration = Duration::from_millis(5);

    #[tokio::test]
    async fn prints_the_latest_step_until_the_work_ends() {
        let mut printed = Vec::new();
        let work = async |progress: Progress| {
            for done in 0..100 {
                progress.report("skipped", done, 100)?;
            }
            progress.report("working", 1, 2)?;
            sleep(20 * SHORT).await;
            Ok::<_, Stopped>("result")
        };
        let result = watch(SHORT, pending(), work, |step| printed.push(step.clone())).await;
        assert_eq!(result.unwrap(), "result");
        assert!(printed.iter().all(|step| step.name == "working"));
        assert!(!printed.is_empty());
    }

    #[tokio::test]
    async fn prints_nothing_if_the_work_is_quick() {
        let work = async |progress: Progress| progress.report("working", 1, 2);
        watch(SHORT, pending(), work, |_| panic!("it was printed"))
            .await
            .unwrap();
    }

    #[tokio::test]
    async fn waits_until_the_work_was_stopped() {
        let mut done = 0;
        let work = async |progress: Progress| {
            loop {
                progress.report("working", done, None)?;
                sleep(SHORT).await;
                done += 1;
            }
            #[expect(unreachable_code, reason = "sets the type")]
            Ok::<(), Stopped>(())
        };
        let result = watch(SHORT, sleep(10 * SHORT), work, |_| {}).await;
        assert!(result.is_err());
        assert!(done > 0);
    }
}
