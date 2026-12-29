//! The config file, the only place secrets are read from. Parameters and environment variables can be
//! seen by others, e.g. in the list of processes.

// The config file is no data of the node (DATA-3).
#![allow(clippy::disallowed_methods, clippy::disallowed_types)]

use std::fs::File;
use std::io::{self, Read};
use std::os::fd::AsFd;
use std::os::unix::fs::MetadataExt;
use std::path::{Path, PathBuf};

use blcks_module_settings::SettingsTree;
use serde::Deserialize;
use zeroize::Zeroizing;

const MAX_SIZE: usize = 64 * 1024;

/// Everything is optional here, because parameters can replace it.
#[derive(Default, Deserialize)]
#[serde(deny_unknown_fields)]
pub(crate) struct Config {
    pub(crate) cluster_secret: Option<Zeroizing<String>>,
    pub(crate) new_cluster_secret: Option<Zeroizing<String>>,
    pub(crate) admin_token: Option<Zeroizing<String>>,
    pub(crate) controller_id: Option<String>,
    pub(crate) controller_data_dir: Option<PathBuf>,
    pub(crate) cluster_listen: Option<String>,
    pub(crate) cluster_advertise_address: Option<String>,
    #[serde(default)]
    pub(crate) cluster_peers: Vec<String>,
    pub(crate) api: Option<String>,
    #[serde(default)]
    pub(crate) ui: bool,
    pub(crate) email_login: Option<EmailLogin>,
    /// Whether this node has the grocery lists. They are not replicated, so only one node should have
    /// them.
    #[serde(default)]
    pub(crate) grocery: bool,
    /// Used in place of OpenRouter, e.g. in tests. It gets the API key and all files that are sent, so only
    /// who can change this file decides about it.
    pub(crate) openrouter_url: Option<String>,
    /// Where the module for HTTPS listens while it is turned on.
    pub(crate) http_listen: Option<String>,
    pub(crate) https_listen: Option<String>,
    /// Used in place of Let's Encrypt, e.g. in tests.
    pub(crate) acme_server: Option<AcmeServer>,
    /// Admin settings of the modules, used in place of the ones of the cluster (SETTINGS-3).
    #[serde(default)]
    pub(crate) modules: SettingsTree,
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
pub(crate) struct AcmeServer {
    /// Of its directory.
    pub(crate) url: String,
    /// A file with the only certificate this server is trusted with, in the PEM format.
    pub(crate) root_certificate: PathBuf,
}

/// Who can log in with a code that is sent by email, and how to send it.
#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
pub(crate) struct EmailLogin {
    pub(crate) addresses: Vec<String>,
    pub(crate) smtp: Smtp,
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
pub(crate) struct Smtp {
    pub(crate) host: String,
    pub(crate) port: Option<u16>,
    #[serde(default)]
    pub(crate) encryption: SmtpEncryption,
    pub(crate) username: Option<String>,
    pub(crate) password: Option<Zeroizing<String>>,
    pub(crate) from: String,
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Deserialize)]
#[serde(rename_all = "lowercase")]
pub(crate) enum SmtpEncryption {
    #[default]
    StartTls,
    Tls,
    None,
}

/// The messages never contain anything from the file.
#[derive(Debug, thiserror::Error)]
pub(crate) enum ConfigError {
    #[error("{0}")]
    Io(#[from] io::Error),
    #[error("other users can access it, use e.g. `chmod 600`")]
    AccessibleByOthers,
    #[error("its group can change it, use e.g. `chmod 600`")]
    ChangeableByGroup,
    #[error("it is in the data directory, but the secret must not be next to the data it protects")]
    InDataDirectory,
    #[error("it is larger than {MAX_SIZE} bytes")]
    TooLarge,
    #[error("it is not valid UTF-8")]
    NotUtf8,
    #[error("line {line}, column {column}: {problem}")]
    Invalid {
        line: u64,
        column: u64,
        problem: &'static str,
    },
}

/// An open config file that was not read yet.
pub(crate) struct ConfigFile {
    file: File,
    /// Without symbolic links, `None` if it is not a regular file, e.g. a pipe.
    path: Option<PathBuf>,
}

impl ConfigFile {
    /// Uses the standard input if the path is `-`.
    pub(crate) fn open(path: &Path) -> Result<Self, ConfigError> {
        if path == Path::new("-") {
            // Without the buffer of the standard library, which can not be erased.
            let file = io::stdin().as_fd().try_clone_to_owned()?.into();
            return Ok(Self { file, path: None });
        }
        let file = File::open(path)?;
        let metadata = file.metadata()?;
        let mode = metadata.mode();
        if mode & 0o007 != 0 {
            return Err(ConfigError::AccessibleByOthers);
        }
        if mode & 0o020 != 0 {
            return Err(ConfigError::ChangeableByGroup);
        }
        let path = metadata.is_file().then(|| path.canonicalize());
        Ok(Self {
            file,
            path: path.transpose()?,
        })
    }

    pub(crate) fn read(&mut self) -> Result<Config, ConfigError> {
        // Has its final size, because growing it would leave copies behind.
        let mut content = Zeroizing::new(vec![0; MAX_SIZE + 1]);
        let mut length = 0;
        while length < content.len() {
            match self.file.read(&mut content[length..]) {
                Ok(0) => break,
                Ok(read) => length += read,
                Err(error) if error.kind() == io::ErrorKind::Interrupted => {}
                Err(error) => return Err(error.into()),
            }
        }
        if length > MAX_SIZE {
            return Err(ConfigError::TooLarge);
        }
        parse(str::from_utf8(&content[..length]).map_err(|_| ConfigError::NotUtf8)?)
    }

    pub(crate) fn check_not_in(&self, data_dir: &Path) -> Result<(), ConfigError> {
        let Some(path) = &self.path else {
            return Ok(());
        };
        match data_dir.canonicalize() {
            Ok(data_dir) if path.starts_with(&data_dir) => Err(ConfigError::InDataDirectory),
            Err(error) if error.kind() != io::ErrorKind::NotFound => Err(error.into()),
            _ => Ok(()),
        }
    }
}

fn parse(content: &str) -> Result<Config, ConfigError> {
    serde_saphyr::from_str(content).map_err(|error| {
        let (line, column) = error
            .location()
            .map_or((1, 1), |location| (location.line(), location.column()));
        // The original message can contain parts of the file, so it is only used to tell what is wrong.
        let message = Zeroizing::new(error.without_snippet().to_string());
        let problem = if message.starts_with("unknown field") {
            "unknown setting"
        } else if message.starts_with("duplicate mapping key") {
            "this setting was already used before"
        } else {
            "invalid YAML, or a value of the wrong type"
        };
        ConfigError::Invalid {
            line,
            column,
            problem,
        }
    })
}

#[cfg(test)]
mod tests {
    use std::fs::{self, Permissions};
    use std::os::unix::fs::PermissionsExt;

    use tempfile::TempDir;

    use super::*;

    const SECRET: &str = "a-secret-that-must-not-be-shown";

    fn write(directory: &TempDir, content: &[u8], mode: u32) -> PathBuf {
        let path = directory.path().join("config.yaml");
        fs::write(&path, content).unwrap();
        fs::set_permissions(&path, Permissions::from_mode(mode)).unwrap();
        path
    }

    fn error_of<T>(result: Result<T, ConfigError>) -> String {
        result.err().expect("it is accepted").to_string()
    }

    #[test]
    fn reads_all_settings() {
        let directory = TempDir::new().unwrap();
        let content = "
            cluster_secret: 0123456
            new_cluster_secret: \"a: b\"
            admin_token: 1e10
            controller_id: node1
            controller_data_dir: /data
            cluster_listen: 0.0.0.0:8080
            cluster_advertise_address: node1:8080
            cluster_peers: [node2:8080, node3:8080]
            api: 127.0.0.1:9090
            ui: true
            grocery: true
            openrouter_url: http://127.0.0.1:9000
            email_login:
              addresses: [admin@example.org]
              smtp:
                host: mail.example.org
                port: 465
                encryption: tls
                username: user
                password: 1e10
                from: blcks@example.org";
        let path = write(&directory, content.as_bytes(), 0o600);
        let config = ConfigFile::open(&path).unwrap().read().unwrap();
        // Not changed, even if they look like numbers.
        assert_eq!(config.cluster_secret.unwrap().as_str(), "0123456");
        assert_eq!(config.new_cluster_secret.unwrap().as_str(), "a: b");
        assert_eq!(config.admin_token.unwrap().as_str(), "1e10");
        assert_eq!(config.controller_id.unwrap(), "node1");
        assert_eq!(config.controller_data_dir.unwrap(), Path::new("/data"));
        assert_eq!(config.cluster_listen.unwrap(), "0.0.0.0:8080");
        assert_eq!(config.cluster_advertise_address.unwrap(), "node1:8080");
        assert_eq!(config.cluster_peers, ["node2:8080", "node3:8080"]);
        assert_eq!(config.api.unwrap(), "127.0.0.1:9090");
        assert!(config.ui && config.grocery);
        assert_eq!(config.openrouter_url.unwrap(), "http://127.0.0.1:9000");
        let email = config.email_login.unwrap();
        assert_eq!(email.addresses, ["admin@example.org"]);
        assert_eq!(email.smtp.host, "mail.example.org");
        assert_eq!(email.smtp.port, Some(465));
        assert_eq!(email.smtp.encryption, SmtpEncryption::Tls);
        assert_eq!(email.smtp.username.unwrap(), "user");
        assert_eq!(email.smtp.password.unwrap().as_str(), "1e10");
        assert_eq!(email.smtp.from, "blcks@example.org");

        let smtp = "{ host: a, from: b, encryption: ENCRYPTION }";
        for (value, expected) in [
            ("starttls", SmtpEncryption::StartTls),
            ("none", SmtpEncryption::None),
        ] {
            let smtp = smtp.replace("ENCRYPTION", value);
            let config = parse(&format!("email_login: {{ addresses: [a], smtp: {smtp} }}"));
            let email = config.ok().unwrap().email_login.unwrap();
            assert_eq!(email.smtp.encryption, expected);
        }
        let without = "email_login: { addresses: [a], smtp: { host: a, from: b } }";
        let email = parse(without).ok().unwrap().email_login.unwrap();
        assert_eq!(email.smtp.encryption, SmtpEncryption::StartTls);

        let config = parse("cluster_secret: a").ok().unwrap();
        assert!(config.cluster_peers.is_empty() && !config.ui && config.cluster_listen.is_none());
    }

    #[test]
    fn settings_3_reads_the_settings_of_modules() {
        let content = "
            modules:
              acme:
                default:
                  enabled: true
                  domain: blcks.example.org";
        let config = parse(content).ok().unwrap();
        let expected = serde_json::json!({ "enabled": true, "domain": "blcks.example.org" });
        assert_eq!(
            config.modules["acme"]["default"],
            *expected.as_object().unwrap()
        );
        assert!(parse("ui: true").ok().unwrap().modules.is_empty());

        let twice = format!("modules: {{ acme: {{ default: {{ a: {SECRET}, a: {SECRET} }} }} }}");
        for content in [twice, format!("modules: {{ acme: {SECRET} }}")] {
            let error = error_of(parse(&content));
            assert!(!error.contains(SECRET), "{error}");
        }
    }

    #[test]
    fn errors_do_not_contain_the_content() {
        for (content, expected) in [
            (
                format!("cluster_secret: \"{SECRET}"),
                "line 1, column 17: invalid",
            ),
            (
                format!("ui: true\ncluster_secret: [{SECRET}]"),
                "line 2, column 17",
            ),
            (format!("ui: {SECRET}"), "wrong type"),
            (format!("cluster_peers: {SECRET}"), "wrong type"),
            (format!("{SECRET}: x"), "unknown setting"),
            (
                format!("email_login: {{ addresses: [], {SECRET}: x }}"),
                "unknown setting",
            ),
            (format!("cluster_secret: {SECRET}: x"), "invalid"),
            (
                format!("cluster_secret: {SECRET}\ncluster_secret: {SECRET}"),
                "line 2, column 1: this setting was already used",
            ),
            (SECRET.to_string(), "line 1"),
        ] {
            let error = error_of(parse(&content));
            assert!(error.contains(expected), "{error}");
            assert!(!error.contains(SECRET), "{error}");
        }
    }

    #[test]
    fn has_to_be_private() {
        let directory = TempDir::new().unwrap();
        for (mode, expected) in [
            (0o604, "other users"),
            (0o602, "other users"),
            (0o620, "group"),
        ] {
            let path = write(&directory, b"", mode);
            let error = error_of(ConfigFile::open(&path));
            assert!(error.contains(expected), "{error}");
        }
        for mode in [0o400, 0o600, 0o640] {
            let path = write(&directory, b"", mode);
            ConfigFile::open(&path).unwrap();
            fs::remove_file(path).unwrap();
        }
    }

    #[test]
    fn must_not_be_in_the_data_directory() {
        let directory = TempDir::new().unwrap();
        let path = write(&directory, b"", 0o600);
        let data_dir = directory.path().join("data");
        let file = ConfigFile::open(&path).unwrap();
        file.check_not_in(&data_dir).unwrap();
        fs::create_dir(&data_dir).unwrap();
        file.check_not_in(&data_dir).unwrap();
        error_of(file.check_not_in(directory.path()));

        // Neither directly, nor with a link.
        let inside = data_dir.join("config.yaml");
        fs::rename(&path, &inside).unwrap();
        std::os::unix::fs::symlink(&inside, &path).unwrap();
        for path in [path, inside] {
            let file = ConfigFile::open(&path).unwrap();
            assert!(error_of(file.check_not_in(&data_dir)).contains("data directory"));
        }
    }

    #[test]
    fn can_be_a_pipe() {
        let (reader, mut writer) = io::pipe().unwrap();
        io::Write::write_all(&mut writer, b"controller_id: node1").unwrap();
        drop(writer);
        let path = format!("/proc/self/fd/{}", std::os::fd::AsRawFd::as_raw_fd(&reader));
        let mut file = ConfigFile::open(Path::new(&path)).unwrap();
        assert_eq!(file.read().unwrap().controller_id.unwrap(), "node1");
        file.check_not_in(Path::new("/")).unwrap();
    }

    #[test]
    fn rejects_unsuitable_files() {
        let directory = TempDir::new().unwrap();
        let read = |content: &[u8]| {
            let path = write(&directory, content, 0o600);
            ConfigFile::open(&path).unwrap().read()
        };
        assert!(error_of(read(&[b'#'; MAX_SIZE + 1])).contains("larger"));
        assert!(error_of(read(b"cluster_secret: \xff")).contains("UTF-8"));
        assert!(read(&[b'#'; MAX_SIZE]).is_ok());
        error_of(ConfigFile::open(&directory.path().join("missing")));
    }
}
