//! The settings of the controller, from the command line, the environment and a file.

pub(crate) mod cli;
mod config;
mod model;
mod options;

pub(crate) use self::options::{ClusterOptions, NoCluster};
