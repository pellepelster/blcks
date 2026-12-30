//! What can be set on the command line (MODULE-10).

use std::path::Path;

use blcks_module::{InvalidParameter, ModuleParameters, ModuleType, Parameter, ParameterValues};

use crate::AcmeModule;
use crate::authority::AcmeServer;

static SERVER: Parameter = Parameter::new(
    "server",
    "URL",
    "Used in place of Let's Encrypt, the URL of the directory of the server",
)
.only_for_tests();
static ROOT_CERTIFICATE: Parameter = Parameter::new(
    "root-certificate",
    "FILE",
    "The only certificate the server is trusted with, in the PEM format",
)
.only_for_tests();

#[derive(Default)]
pub struct AcmeParameters {
    /// Replaces Let's Encrypt.
    pub(crate) server: Option<AcmeServer>,
}

impl ModuleParameters for AcmeParameters {
    const MODULE_TYPE: ModuleType = AcmeModule::TYPE;
    const PARAMETERS: &'static [&'static Parameter] = &[&SERVER, &ROOT_CERTIFICATE];

    fn parse(values: &ParameterValues) -> Result<Self, InvalidParameter> {
        let invalid = |parameter, problem: &str| InvalidParameter {
            parameter,
            problem: problem.to_string(),
        };
        let (url, root) = match (values.get(&SERVER), values.get(&ROOT_CERTIFICATE)) {
            (None, None) => return Ok(Self::default()),
            (Some(url), Some(root)) => (url, root),
            (Some(_), None) => {
                return Err(invalid(&ROOT_CERTIFICATE, "it is needed for the server"));
            }
            (None, Some(_)) => {
                return Err(invalid(&SERVER, "it is needed for the certificate"));
            }
        };
        if !url.starts_with("https://") {
            return Err(invalid(&SERVER, "it has to start with https://"));
        }
        let server = AcmeServer::new(url.to_string(), Path::new(root));
        let server = server.map_err(|problem| invalid(&ROOT_CERTIFICATE, &problem))?;
        Ok(Self {
            server: Some(server),
        })
    }
}

#[cfg(test)]
mod tests {
    use rcgen::{CertificateParams, KeyPair};
    use tempfile::TempDir;

    use super::*;

    #[test]
    fn module_10_the_server_needs_its_certificate() {
        let directory = TempDir::new().unwrap();
        let write = |name: &str, content: &str| {
            let path = directory.path().join(name);
            std::fs::write(&path, content).unwrap();
            path.to_str().unwrap().to_string()
        };
        let parameters = CertificateParams::new(vec!["localhost".to_string()]).unwrap();
        let certificate = parameters.self_signed(&KeyPair::generate().unwrap());
        let valid = write("valid.pem", &certificate.unwrap().pem());
        let wrong = write("wrong.pem", "wrong");
        let missing = directory.path().join("missing.pem");
        let parse = |server: Option<&str>, root: Option<&str>| {
            let mut values = ParameterValues::default();
            for (parameter, value) in [(&SERVER, server), (&ROOT_CERTIFICATE, root)] {
                if let Some(value) = value {
                    values.set(parameter, value.to_string());
                }
            }
            AcmeParameters::parse(&values).map(|parameters| parameters.server)
        };
        let url = "https://localhost:1/dir";
        assert!(parse(None, None).unwrap().is_none());
        let server = parse(Some(url), Some(&valid)).unwrap().unwrap();
        assert_eq!(server.url(), url);
        for (server, root, expected) in [
            (Some(url), None, &ROOT_CERTIFICATE),
            (None, Some(&*valid), &SERVER),
            (Some("http://localhost:1/dir"), Some(&*valid), &SERVER),
            (Some(url), Some(&*wrong), &ROOT_CERTIFICATE),
            (Some(url), missing.to_str(), &ROOT_CERTIFICATE),
        ] {
            let error = parse(server, root).err().unwrap();
            assert!(std::ptr::eq(error.parameter, expected), "{error:?}");
        }
    }
}
