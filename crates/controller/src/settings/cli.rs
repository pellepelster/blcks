//! Command line arguments, and how they are combined with the config file.

use std::net::{IpAddr, Ipv4Addr, Ipv6Addr, SocketAddr};
use std::path::PathBuf;

use blcks_authentication::is_jwt;
use blcks_encryption::Secret;
use blcks_http_api::Api;
use blcks_module::{InvalidParameter, ModuleParameters, ParameterValues};
use blcks_module_acme::AcmeParameters;
use blcks_module_openrouter::OpenRouterParameters;
use blcks_module_session_authority::SessionAuthority;
use blcks_raft::{PeerAddress, parse_node_id};
use clap::error::ErrorKind;
use clap::{Arg, ArgMatches, CommandFactory, FromArgMatches, Parser, Subcommand};
use zeroize::Zeroizing;

use super::ClusterOptions;
use super::config::{Config, ConfigError, ConfigFile};
use crate::controller::ControllerOptions;
use crate::process::protect_memory;

const DEFAULT_LISTEN_ADDRESS: SocketAddr = SocketAddr::new(IpAddr::V4(Ipv4Addr::LOCALHOST), 8080);
const DEFAULT_CONTROLLER_DATA_DIR: &str = "blcks-data";
const DEFAULT_API_ADDRESS: SocketAddr = SocketAddr::new(IpAddr::V4(Ipv4Addr::LOCALHOST), 9090);
/// Only used while the module for HTTPS is turned on.
const DEFAULT_HTTP_ADDRESS: SocketAddr = SocketAddr::new(IpAddr::V6(Ipv6Addr::UNSPECIFIED), 80);
const DEFAULT_HTTPS_ADDRESS: SocketAddr = SocketAddr::new(IpAddr::V6(Ipv6Addr::UNSPECIFIED), 443);

#[derive(Parser)]
#[command(name = "blcks", version)]
struct Args {
    #[command(subcommand)]
    command: Option<ArgsCommand>,

    /// Private YAML file with the secret of the cluster, the admin token, and how to reach the other
    /// nodes, `-` for the standard input. Parameters replace its settings
    #[arg(long, value_name = "FILE", global = true)]
    config: Option<PathBuf>,

    /// Name of this node, has to be unique within the cluster, defaults to the hostname
    #[arg(long, value_parser = parse_node_id)]
    controller_id: Option<String>,

    /// Address to listen on for other nodes [default: 127.0.0.1:8080]
    #[arg(long, value_name = "ADDRESS")]
    cluster_listen: Option<SocketAddr>,

    /// Address other nodes can reach this node at, defaults to the listen address. Nodes that only
    /// listen on a loopback address receive all data, but do not vote
    #[arg(long, value_name = "HOST:PORT")]
    cluster_advertise_address: Option<PeerAddress>,

    /// Start a new cluster, ignored if this node already belongs to one
    #[arg(long, conflicts_with = "cluster_peer")]
    cluster_bootstrap: bool,

    /// Node to connect to for joining its cluster, can be repeated
    #[arg(long, value_name = "HOST:PORT")]
    cluster_peer: Vec<PeerAddress>,

    /// Directory for the state of this node, each module has its own directory in `modules`
    /// [default: blcks-data]
    #[arg(long, value_name = "DIRECTORY", global = true)]
    controller_data_dir: Option<PathBuf>,

    /// Loopback address for the HTTP API, which is disabled by default. Requires `admin_token` in the
    /// config file
    #[arg(long, value_name = "ADDRESS")]
    api: Option<SocketAddr>,

    /// Serve the web app at `/console/` of the address of the HTTP API, which defaults to 127.0.0.1:9090 then.
    /// The app asks for the admin token
    #[arg(long)]
    ui: bool,

    /// Store grocery lists on this node. Other nodes do not get them, so only one node should have
    /// them
    #[arg(long)]
    grocery: bool,

    /// Address that leads to HTTPS while it is turned on in the web app
    #[arg(long, value_name = "ADDRESS", default_value_t = DEFAULT_HTTP_ADDRESS)]
    http_listen: SocketAddr,

    /// Address for HTTPS while it is turned on in the web app
    #[arg(long, value_name = "ADDRESS", default_value_t = DEFAULT_HTTPS_ADDRESS)]
    https_listen: SocketAddr,
}

#[derive(Subcommand)]
enum ArgsCommand {
    /// Change the secret the state of this node is encrypted with, from `cluster_secret` to
    /// `new_cluster_secret` of the config file. The node has to be stopped. If it is interrupted, run
    /// it again with the same secrets. All nodes of a cluster need the same secret, so stop all of
    /// them, run this for each one, and start them with the new secret
    RotateSecret,
}

pub(crate) fn exit_with_usage(kind: ErrorKind, message: impl std::fmt::Display) -> ! {
    command().error(kind, message).exit()
}

fn invalid(message: impl std::fmt::Display) -> ! {
    exit_with_usage(ErrorKind::ValueValidation, message)
}

fn missing(message: impl std::fmt::Display) -> ! {
    exit_with_usage(ErrorKind::MissingRequiredArgument, message)
}

fn parse_secret(setting: &str, value: Option<Zeroizing<String>>) -> Secret {
    let Some(value) = value else {
        missing(format!(
            "`{setting}` is missing in the config file (generate one with e.g. `openssl rand -hex \
             32`)"
        ))
    };
    Secret::new(value).unwrap_or_else(|error| invalid(format!("`{setting}` is {error}")))
}

fn parse_admin_token(value: Option<Zeroizing<String>>, cluster_secret: &Secret) -> Secret {
    let token = parse_secret("admin_token", value);
    if !token.as_bytes().iter().all(u8::is_ascii_graphic) {
        invalid(
            "`admin_token` must only consist of printable ASCII characters without spaces, \
             because it is sent in an HTTP header",
        );
    }
    if is_jwt(token.as_bytes()) {
        invalid("`admin_token` must not be a JWT, because these are only created by a login");
    }
    if token.as_bytes() == cluster_secret.as_bytes() {
        invalid(
            "`admin_token` must be different from `cluster_secret`, which allows to join the \
             cluster",
        );
    }
    token
}

/// A setting of the config file. The error does not contain the value.
fn parse_setting<T>(
    setting: &str,
    value: &str,
    parse: impl FnOnce(&str) -> Result<T, String>,
) -> T {
    parse(value).unwrap_or_else(|error| invalid(format!("`{setting}` of the config file: {error}")))
}

fn socket_address(value: &str) -> Result<SocketAddr, String> {
    value
        .parse()
        .map_err(|_| "expected <ip address:port>".to_string())
}

fn peer_address(value: &str) -> Result<PeerAddress, String> {
    value.parse().map_err(str::to_string)
}

fn default_controller_id() -> String {
    let hostname = gethostname::gethostname().to_string_lossy().into_owned();
    parse_node_id(&hostname).unwrap_or_else(|error| {
        invalid(format!(
            "the hostname '{hostname}' can not be used, set --controller-id: {error}"
        ))
    })
}

fn default_advertised_address(listen: SocketAddr) -> Option<PeerAddress> {
    if listen.ip().is_unspecified() {
        missing(format!(
            "--cluster-advertise-address is required when listening on {listen}, because other \
             nodes need to know which address to connect to"
        ));
    }
    if listen.ip().is_loopback() {
        return None;
    }
    let address = listen.to_string().parse();
    Some(address.unwrap_or_else(|error: &str| invalid(error)))
}

pub(crate) enum Command {
    Run(Box<ControllerOptions>),
    RotateSecret {
        controller_data_dir: PathBuf,
        cluster_secret: Secret,
        new_cluster_secret: Secret,
    },
}

/// Exits if the arguments, or the config file, are not valid.
pub(crate) fn parse() -> Command {
    let matches = command().get_matches();
    let args = Args::from_arg_matches(&matches).unwrap_or_else(|error| error.exit());
    let openrouter = parameters_of(&matches).unwrap_or_else(|error| invalid(error));
    let acme = parameters_of(&matches).unwrap_or_else(|error| invalid(error));
    let Some(path) = &args.config else {
        missing(
            "--config is required, a private YAML file that contains at least `cluster_secret`",
        );
    };
    let fail = |error: ConfigError| -> ! {
        invalid(format!("the config file {}: {error}", path.display()))
    };
    let mut file = ConfigFile::open(path).unwrap_or_else(|error| fail(error));
    // Before there are secrets in the memory, but after opening the file, which could be in /proc.
    if let Err(error) = protect_memory() {
        invalid(format!("could not protect the memory: {error}"));
    }
    let config = file.read().unwrap_or_else(|error| fail(error));
    let controller_data_dir = (args.controller_data_dir.clone())
        .or_else(|| config.controller_data_dir.clone())
        .unwrap_or_else(|| DEFAULT_CONTROLLER_DATA_DIR.into());
    file.check_not_in(&controller_data_dir)
        .unwrap_or_else(|error| fail(error));

    match args.command {
        Some(ArgsCommand::RotateSecret) => {
            let cluster_secret = parse_secret("cluster_secret", config.cluster_secret);
            let new_cluster_secret = parse_secret("new_cluster_secret", config.new_cluster_secret);
            if cluster_secret.as_bytes() == new_cluster_secret.as_bytes() {
                invalid("`new_cluster_secret` must be different from `cluster_secret`");
            }
            Command::RotateSecret {
                controller_data_dir,
                cluster_secret,
                new_cluster_secret,
            }
        }
        None => Command::Run(Box::new(parse_options(
            args,
            openrouter,
            acme,
            config,
            controller_data_dir,
        ))),
    }
}

/// The arguments of the node, and the ones that its modules describe (MODULE-10).
fn command() -> clap::Command {
    Args::command()
        .args(args_of::<OpenRouterParameters>())
        .args(args_of::<AcmeParameters>())
}

fn args_of<P: ModuleParameters>() -> impl Iterator<Item = Arg> {
    P::PARAMETERS.iter().map(|parameter| {
        let name = parameter.full_name(P::MODULE_TYPE);
        Arg::new(name.clone())
            .long(name)
            .value_name(parameter.value_name)
            .help(parameter.description)
            .hide(parameter.only_for_tests)
    })
}

/// Gives a module only its own parameters.
fn parameters_of<P: ModuleParameters>(matches: &ArgMatches) -> Result<P, String> {
    let mut values = ParameterValues::default();
    for parameter in P::PARAMETERS {
        let name = parameter.full_name(P::MODULE_TYPE);
        if let Some(value) = matches.get_one::<String>(&name) {
            values.set(parameter, value.clone());
        }
    }
    P::parse(&values).map_err(|InvalidParameter { parameter, problem }| {
        format!("--{}: {problem}", parameter.full_name(P::MODULE_TYPE))
    })
}

fn parse_options(
    args: Args,
    openrouter: OpenRouterParameters,
    acme: AcmeParameters,
    config: Config,
    controller_data_dir: PathBuf,
) -> ControllerOptions {
    if config.new_cluster_secret.is_some() {
        invalid(
            "`new_cluster_secret` is in the config file: run `blcks rotate-secret` if this was \
             not done yet, then use its value for `cluster_secret`, and remove it",
        );
    }
    let cluster_secret = parse_secret("cluster_secret", config.cluster_secret);
    let sessions = SessionAuthority::derive(&cluster_secret);

    let listen = (args.cluster_listen)
        .or_else(|| {
            Some(parse_setting(
                "cluster_listen",
                &config.cluster_listen?,
                socket_address,
            ))
        })
        .unwrap_or(DEFAULT_LISTEN_ADDRESS);
    let controller_id = (args.controller_id)
        .or_else(|| {
            Some(parse_setting(
                "controller_id",
                &config.controller_id?,
                |id| parse_node_id(id).map_err(str::to_string),
            ))
        })
        .unwrap_or_else(default_controller_id);
    let advertise_address = (args.cluster_advertise_address)
        .or_else(|| {
            Some(parse_setting(
                "cluster_advertise_address",
                &config.cluster_advertise_address?,
                peer_address,
            ))
        })
        .or_else(|| default_advertised_address(listen));
    // A new cluster is not joined, so --cluster-bootstrap also replaces the peers of the config
    // file.
    let peers = if args.cluster_peer.is_empty() && !args.cluster_bootstrap {
        let peers = config.cluster_peers.iter();
        peers
            .map(|peer| parse_setting("cluster_peers", peer, peer_address))
            .collect()
    } else {
        args.cluster_peer
    };

    if args.ui && !Api::has_ui() {
        invalid(
            "this binary was built without the web apps, run `mise run ui:build` before building it",
        );
    }
    let api = args.api.or(args.ui.then_some(DEFAULT_API_ADDRESS));
    if api.is_some_and(|api| !api.ip().is_loopback()) {
        invalid("--api must be a loopback address, because the API is not encrypted");
    }
    let api = api.map(|address| {
        (
            address,
            parse_admin_token(config.admin_token, &cluster_secret),
        )
    });
    ControllerOptions {
        controller_data_dir,
        cluster: ClusterOptions {
            secret: cluster_secret,
            controller_id,
            advertise_address,
            listen,
            bootstrap: args.cluster_bootstrap,
            peers,
        },
        api,
        ui: args.ui,
        sessions,
        grocery: args.grocery,
        openrouter,
        http_listen: args.http_listen,
        https_listen: args.https_listen,
        acme,
        dummy_user: true,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn matches(args: &[&str]) -> Result<ArgMatches, clap::Error> {
        let start = ["blcks", "--config", "-"];
        command().try_get_matches_from(start.iter().chain(args))
    }

    #[test]
    fn module_10_modules_add_their_parameters() {
        // Fails if a name is used twice.
        command().debug_assert();
        let args = command();
        let own = Args::command();
        let is_own = |arg: &&Arg| own.get_arguments().any(|own| own.get_id() == arg.get_id());
        let added = args.get_arguments().filter(|arg| !is_own(arg));
        let added: Vec<_> = added.filter_map(Arg::get_long).collect();
        let expected = ["openrouter-url", "acme-server", "acme-root-certificate"];
        assert_eq!(added, expected);
        // They are only for tests.
        let help = command().render_long_help().to_string();
        assert!(help.contains("--https-listen"));
        for name in expected {
            assert!(!help.contains(name), "{name}");
        }
    }

    #[test]
    fn module_10_each_module_gets_its_own_values() {
        let matches = |args| matches(args).unwrap();
        let url = matches(&["--openrouter-url", "http://example.org"]);
        let error = parameters_of::<OpenRouterParameters>(&url).err().unwrap();
        assert!(error.starts_with("--openrouter-url: "), "{error}");
        assert!(parameters_of::<AcmeParameters>(&url).is_ok());

        let server = matches(&["--acme-server", "https://localhost"]);
        let error = parameters_of::<AcmeParameters>(&server).err().unwrap();
        let expected = "--acme-root-certificate: it is needed for the server";
        assert_eq!(error, expected);
        assert!(parameters_of::<OpenRouterParameters>(&server).is_ok());
    }

    #[test]
    fn reads_the_arguments() {
        let args = |args| Args::from_arg_matches(&matches(args).unwrap()).unwrap();
        let default = args(&[]);
        assert!(!default.grocery && !default.ui);
        assert_eq!(default.http_listen.to_string(), "[::]:80");
        assert_eq!(default.https_listen.to_string(), "[::]:443");
        let changed = args(&["--grocery", "--https-listen", "127.0.0.1:1"]);
        assert!(changed.grocery);
        assert_eq!(changed.https_listen.to_string(), "127.0.0.1:1");
        assert!(matches(&["--http-listen", "x"]).is_err());
    }
}
