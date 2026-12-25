//! Lets work that takes some time report its progress, and be stopped.

use std::fmt;

use tokio::sync::watch;

/// Only keeps the latest step, so reporting never waits for the receiver.
#[derive(Clone)]
pub struct Progress(watch::Sender<Step>);

#[derive(Clone, Debug, Default, PartialEq)]
pub struct Step {
    pub name: &'static str,
    pub done: usize,
    /// `None` if it is not known.
    pub total: Option<usize>,
}

/// Nobody is interested in the result anymore.
#[derive(Debug, thiserror::Error)]
#[error("it was stopped")]
pub struct Stopped;

impl Progress {
    /// The work is stopped by dropping the receiver.
    pub fn new() -> (Self, watch::Receiver<Step>) {
        let (sender, receiver) = watch::channel(Step::default());
        (Self(sender), receiver)
    }

    /// Only call this where the work can be interrupted, and end it in case of an error.
    pub fn report(
        &self,
        name: &'static str,
        done: usize,
        total: impl Into<Option<usize>>,
    ) -> Result<(), Stopped> {
        let total = total.into();
        let step = Step { name, done, total };
        self.0.send(step).map_err(|_| Stopped)
    }
}

impl fmt::Display for Step {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        let Self { name, done, total } = self;
        f.write_str(if name.is_empty() { "starting" } else { name })?;
        match total {
            Some(total) if *total > 0 => {
                write!(f, ", {done} of {total} ({} %)", done * 100 / total)
            }
            _ => Ok(()),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn describes_a_step() {
        let step = |name, done, total| Step { name, done, total }.to_string();
        assert_eq!(step("", 0, None), "starting");
        assert_eq!(step("reading", 3, None), "reading");
        assert_eq!(step("reading", 0, Some(0)), "reading");
        assert_eq!(step("reading", 1, Some(3)), "reading, 1 of 3 (33 %)");
    }
}
