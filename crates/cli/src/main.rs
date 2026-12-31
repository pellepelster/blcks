//! Uses the API of a node on the command line. Knows nothing about its internals, only the API.

mod client;
mod commands;
mod constants;
mod error;
mod input;
mod model;
mod output;
#[cfg(test)]
mod tests;

use std::env;
use std::process::ExitCode;

use clap::error::ErrorKind;
use clap::{CommandFactory, Parser, Subcommand};
use reqwest::Method;
use serde_json::json;

use crate::client::Client;
use crate::commands::Context;
use crate::constants::{ACME, LOCAL_URL, MODULE_HELP, TOKEN_VARIABLE};
use crate::error::Error;

/// Uses the API of a node of blcks. The admin token has to be in the environment variable BLCKS_ADMIN_TOKEN
#[derive(Parser)]
#[command(name = "blcks-cli", version, after_help = MODULE_HELP)]
struct Args {
    /// Where the node is. Has to start with https://, unless it is this computer
    #[arg(long, global = true, env = "BLCKS_URL", default_value = LOCAL_URL)]
    url: String,

    /// Write the answer of the node as JSON
    #[arg(long, global = true)]
    json: bool,

    #[command(subcommand)]
    command: Command,
}

#[derive(Subcommand)]
enum Command {
    /// Show who the token belongs to
    Whoami,
    /// Show the health of all nodes and their modules. Fails if the node is unavailable
    Health,
    /// Show the commands of all modules that can be configured, and their values
    Modules,
    /// Send any request, e.g. `api get /v1/logins`
    Api {
        #[arg(value_parser = parse_method)]
        method: Method,
        /// Starts with /v1/
        #[arg(value_parser = parse_path)]
        path: String,
        /// JSON, `-` for the standard input
        content: Option<String>,
    },
    /// The nodes of the cluster and the key-value store
    #[command(subcommand)]
    Cluster(ClusterCommand),
    /// Who can log in
    #[command(subcommand)]
    Users(UsersCommand),
    /// HTTPS
    #[command(subcommand)]
    Acme(AcmeCommand),
    /// Of any other module (CLI-1).
    #[command(external_subcommand)]
    Module(Vec<String>),
}

#[derive(Subcommand)]
enum ClusterCommand {
    /// Show the nodes of the cluster
    Status,
    /// Read and change the key-value store
    #[command(subcommand)]
    Kv(KvCommand),
    #[command(external_subcommand)]
    Module(Vec<String>),
}

#[derive(Subcommand)]
enum KvCommand {
    Get {
        key: String,
    },
    Set {
        key: String,
        /// Is read from the standard input if it is missing
        value: Option<String>,
    },
    Delete {
        key: String,
        /// Do not ask
        #[arg(long)]
        yes: bool,
    },
}

#[derive(Subcommand)]
enum UsersCommand {
    List,
    Add {
        email: String,
        #[arg(long, default_value = "")]
        name: String,
    },
    /// Delete a user, their sessions end. Their private lists are deleted after 30 days
    Delete {
        email: String,
        /// Do not ask
        #[arg(long)]
        yes: bool,
    },
    /// End all sessions of a user, also of their apps
    SignOut {
        email: String,
    },
    #[command(external_subcommand)]
    Module(Vec<String>),
}

#[derive(Subcommand)]
enum AcmeCommand {
    /// Turn HTTPS on with a certificate from Let's Encrypt, and wait until it is there. The domain has to lead to
    /// the nodes, and the ports 80 and 443 have to be reachable
    Setup {
        /// E.g. blcks.example.org
        domain: String,
        /// Of the account at Let's Encrypt
        #[arg(long, default_value = "")]
        email: String,
        /// You accept the terms of Let's Encrypt, see https://letsencrypt.org/repository
        #[arg(long, required = true)]
        accept_terms: bool,
        /// Only try it. Browsers do not trust the certificate, but Let's Encrypt allows more attempts
        #[arg(long)]
        test_server: bool,
    },
    #[command(external_subcommand)]
    Module(Vec<String>),
}

/// What follows the path of a module (CLI-1).
#[derive(Parser)]
#[command(name = "blcks-cli <module>")]
struct ModuleArgs {
    #[arg(long, global = true)]
    url: Option<String>,

    /// Write the answer of the node as JSON
    #[arg(long, global = true)]
    json: bool,

    #[command(subcommand)]
    command: ModuleCommand,
}

#[derive(Subcommand)]
enum ModuleCommand {
    /// Turn the module on
    Enable,
    /// Turn the module off
    Disable,
    /// Show the configuration, but never the secret values. Or change some values, all others stay the same
    Config {
        /// `name=value`, or only `name` to be asked for the value. A secret value can only be entered this way
        values: Vec<String>,
    },
    /// Show the health of the module on this node, with all details
    Health,
}

/// The path of the module, and what to do with it. The path ends before the first command.
fn parse_module(words: &[String]) -> Result<(String, ModuleArgs), clap::Error> {
    let command = ModuleArgs::command();
    let is_command = |word: &String| command.find_subcommand(word).is_some();
    let end = words.iter().skip(1).position(is_command);
    let end = end.map_or(words.len(), |index| index + 1);
    let (path, rest) = words.split_at(end);
    if rest.is_empty() {
        let message = format!(
            "`{}` is no command. {MODULE_HELP}",
            output::printable(&path.join(" "))
        );
        return Err(Args::command().error(ErrorKind::InvalidSubcommand, message));
    }
    let name = format!("blcks-cli {}", path.join(" "));
    let args = ModuleArgs::try_parse_from(std::iter::once(&name).chain(rest))?;
    Ok((path.join("/"), args))
}

fn parse_method(method: &str) -> Result<Method, String> {
    let method = method.to_uppercase();
    match method.as_str() {
        "GET" | "POST" | "PUT" | "DELETE" => Ok(method.parse().expect("the method is valid")),
        _ => Err("expected get, post, put or delete".to_string()),
    }
}

fn parse_path(path: &str) -> Result<String, String> {
    if path.starts_with("/v1/") {
        Ok(path.to_string())
    } else {
        Err("it has to start with /v1/".to_string())
    }
}

#[tokio::main(flavor = "current_thread")]
async fn main() -> ExitCode {
    match run(Args::parse()).await {
        Ok(()) => ExitCode::SUCCESS,
        Err(error) => {
            for line in error.to_string().lines() {
                eprintln!("error: {}", output::printable(line));
            }
            ExitCode::FAILURE
        }
    }
}

/// The same for all modules.
async fn run_module(mut context: Context, words: &[String]) -> Result<(), Error> {
    let (path, args) = parse_module(words).unwrap_or_else(|error| error.exit());
    context.json |= args.json;
    if let Some(url) = args.url {
        context.client = Client::new(&url, &token()?)?;
    }
    match args.command {
        ModuleCommand::Enable => context.turn(&path, true).await,
        ModuleCommand::Disable => context.turn(&path, false).await,
        ModuleCommand::Config { values } if values.is_empty() => context.configuration(&path).await,
        ModuleCommand::Config { values } => context.configure(&path, &values).await,
        ModuleCommand::Health => context.module_health(&path).await,
    }
}

fn token() -> Result<String, Error> {
    let token = env::var(TOKEN_VARIABLE).unwrap_or_default();
    if token.is_empty() {
        return Err(Error::NoToken);
    }
    Ok(token)
}

/// The words of a module that also has own commands.
fn with_type(module_type: &str, words: Vec<String>) -> Vec<String> {
    std::iter::once(module_type.to_string())
        .chain(words)
        .collect()
}

async fn run(args: Args) -> Result<(), Error> {
    let context = Context {
        client: Client::new(&args.url, &token()?)?,
        json: args.json,
    };
    match args.command {
        Command::Whoami => context.whoami().await,
        Command::Health => context.health().await,
        Command::Modules => context.modules().await,
        Command::Api {
            method,
            path,
            content,
        } => context.call(method, &path, content).await,
        Command::Cluster(command) => match command {
            ClusterCommand::Status => context.status().await,
            ClusterCommand::Kv(KvCommand::Get { key }) => context.value(&key).await,
            ClusterCommand::Kv(KvCommand::Set { key, value }) => {
                context.set_value(&key, value).await
            }
            ClusterCommand::Kv(KvCommand::Delete { key, yes }) => {
                context.delete_value(&key, yes).await
            }
            ClusterCommand::Module(words) => {
                run_module(context, &with_type("cluster", words)).await
            }
        },
        Command::Users(command) => match command {
            UsersCommand::List => context.users().await,
            UsersCommand::Add { email, name } => context.add_user(email, name).await,
            UsersCommand::Delete { email, yes } => context.delete_user(&email, yes).await,
            UsersCommand::SignOut { email } => context.sign_out(&email).await,
            UsersCommand::Module(words) => run_module(context, &with_type("users", words)).await,
        },
        Command::Acme(command) => match command {
            AcmeCommand::Setup {
                domain,
                email,
                accept_terms,
                test_server,
            } => {
                let changes = json!({
                    "domain": domain,
                    "email": email,
                    "accept-terms": accept_terms,
                    "test-server": test_server,
                });
                context.set_up_https(&domain, changes).await
            }
            AcmeCommand::Module(words) => run_module(context, &with_type(ACME, words)).await,
        },
        Command::Module(words) => run_module(context, &words).await,
    }
}
