// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

mod constants;
mod controller;
mod ended_sessions;
mod process;
mod rotation;
mod settings;
#[cfg(test)]
mod tests;

use std::path::Path;

use blcks_encryption::Secret;
use blcks_module::BoxError;
use clap::error::ErrorKind;
use tokio::sync::Notify;

use crate::controller::{Controller, ControllerOptions};
use crate::process::StopSignal;
use crate::settings::NoCluster;
use crate::settings::cli::{self, Command};

#[tokio::main]
async fn main() -> Result<(), BoxError> {
    match cli::parse() {
        Command::Run(options) => run(*options).await,
        Command::RotateSecret {
            controller_data_dir,
            cluster_secret,
            new_cluster_secret,
        } => rotate_secret(&controller_data_dir, cluster_secret, new_cluster_secret).await,
    }
}

/// Runs a node until it fails, or the process receives a signal to stop.
async fn run(options: ControllerOptions) -> Result<(), BoxError> {
    let controller = Controller::new(options);
    let stop = StopSignal::new()?;
    let running = async {
        controller.start().await?;
        controller.run().await
    };
    match stop.run(|| controller.stop(), running).await {
        Err(error) if error.is::<NoCluster>() => cli::exit_with_usage(
            ErrorKind::MissingRequiredArgument,
            format!(
                "{error}, use --cluster-bootstrap to start a new one, or --cluster-peer to join \
                 an existing one"
            ),
        ),
        result => result,
    }
}

/// Exits if the secret could not be changed.
async fn rotate_secret(
    controller_data_dir: &Path,
    cluster_secret: Secret,
    new_cluster_secret: Secret,
) -> Result<(), BoxError> {
    let stop = StopSignal::new()?;
    let stopped = Notify::new();
    let rotation = controller::rotate_secret(
        controller_data_dir,
        cluster_secret,
        new_cluster_secret,
        stopped.notified(),
    );
    let result = stop.run(|| stopped.notify_one(), rotation).await;
    let (worked, text) = rotation::explain(controller_data_dir, result);
    if worked {
        println!("{text}");
        Ok(())
    } else {
        eprintln!("{text}");
        std::process::exit(1);
    }
}
