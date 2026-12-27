//! Protects the memory of the process, and handles its signals.

use std::io;
use std::pin::pin;
use std::time::Duration;

use rustix::process::{DumpableBehavior, Resource, Rlimit, set_dumpable_behavior, setrlimit};
use tokio::signal::unix::{Signal, SignalKind, signal};
use tokio::time::Instant;

/// Signals within this time belong together, e.g. if a terminal and a script both send one.
const SAME_SIGNAL: Duration = Duration::from_secs(1);

/// Prevents core dumps, and that other processes of the same user can read the memory. Files in
/// `/proc/self` can not be opened anymore after this. Not done in debug builds, so that debuggers
/// work.
pub(crate) fn protect_memory() -> io::Result<()> {
    if cfg!(debug_assertions) {
        return Ok(());
    }
    let none = Rlimit {
        current: Some(0),
        maximum: Some(0),
    };
    setrlimit(Resource::Core, none)?;
    set_dumpable_behavior(DumpableBehavior::NotDumpable)?;
    Ok(())
}

/// Tells when the process should stop.
pub(crate) struct StopSignal {
    terminate: Signal,
    interrupt: Signal,
}

impl StopSignal {
    /// Without this, signals are ignored when running as the first process of a container. From now on
    /// they do not end the process anymore.
    pub(crate) fn new() -> io::Result<Self> {
        Ok(Self {
            terminate: signal(SignalKind::terminate())?,
            interrupt: signal(SignalKind::interrupt())?,
        })
    }

    /// Runs the work, and calls `stop` once a signal is received. The work should end then. If it does
    /// not, another signal ends the process at once, which is as safe as a crash.
    pub(crate) async fn run<T>(mut self, stop: impl FnOnce(), work: impl Future<Output = T>) -> T {
        let mut work = pin!(work);
        tokio::select! {
            result = &mut work => return result,
            () = self.received() => stop(),
        }
        let stopped = Instant::now();
        loop {
            tokio::select! {
                result = &mut work => return result,
                () = self.received() => if stopped.elapsed() >= SAME_SIGNAL {
                    eprintln!("ended before everything was stopped");
                    std::process::exit(1);
                },
            }
        }
    }

    async fn received(&mut self) {
        tokio::select! {
            _ = self.terminate.recv() => {}
            _ = self.interrupt.recv() => {}
        }
    }
}

#[cfg(test)]
mod tests {
    use std::future::pending;
    use std::io::{BufRead, BufReader};
    use std::process::{Child, Command, Stdio};
    use std::thread::sleep;

    use rustix::process::{Pid, Signal, kill_process};

    use super::*;

    /// Set for the process that is started by the test.
    const VARIABLE: &str = "BLCKS_TEST_SIGNALS";

    fn send(process: &Child, signal: Signal) {
        kill_process(Pid::from_child(process), signal).unwrap();
    }

    /// Uses a process of its own, because it is ended.
    #[test]
    fn a_later_signal_ends_work_that_does_not_stop() {
        let mut process = Command::new(std::env::current_exe().unwrap())
            .args(["--ignored", "--exact", "--nocapture"])
            .arg("process::tests::work_that_does_not_stop")
            .env(VARIABLE, "1")
            .stdout(Stdio::piped())
            .stderr(Stdio::piped())
            .spawn()
            .unwrap();
        let mut lines = BufReader::new(process.stdout.take().unwrap()).lines();
        let mut wait_for = |text: &str| {
            let found = lines.any(|line| line.unwrap().contains(text));
            assert!(found, "the process ended without: {text}");
        };
        wait_for("work started");
        send(&process, Signal::INT);
        wait_for("work should stop");
        // Belongs to the first one.
        send(&process, Signal::TERM);
        sleep(SAME_SIGNAL + Duration::from_millis(200));
        assert!(process.try_wait().unwrap().is_none());

        send(&process, Signal::INT);
        let output = process.wait_with_output().unwrap();
        assert_eq!(output.status.code(), Some(1));
        let errors = String::from_utf8_lossy(&output.stderr);
        assert!(
            errors.contains("ended before everything was stopped"),
            "{errors}"
        );
    }

    #[tokio::test]
    #[ignore = "only started by a_later_signal_ends_work_that_does_not_stop"]
    async fn work_that_does_not_stop() {
        if std::env::var_os(VARIABLE).is_none() {
            return;
        }
        let work = async {
            println!("work started");
            pending::<()>().await;
        };
        let signal = StopSignal::new().unwrap();
        signal.run(|| println!("work should stop"), work).await;
    }
}
