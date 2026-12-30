//! What can be set on the command line (MODULE-10).

use blcks_module::{InvalidParameter, ModuleParameters, ModuleType, Parameter, ParameterValues};

use crate::OpenRouterModule;
use crate::client::Client;

static URL: Parameter = Parameter::new(
    "url",
    "URL",
    "Used in place of OpenRouter. Gets the API key and all files that are sent",
)
.only_for_tests();

/// A server at a different URL gets the API key and all files, so the URL is not one of the settings.
#[derive(Default)]
pub struct OpenRouterParameters {
    pub(crate) url: Option<String>,
}

impl ModuleParameters for OpenRouterParameters {
    const MODULE_TYPE: ModuleType = OpenRouterModule::TYPE;
    const PARAMETERS: &'static [&'static Parameter] = &[&URL];

    fn parse(values: &ParameterValues) -> Result<Self, InvalidParameter> {
        let url = values.get(&URL);
        Client::new(url).map_err(|error| InvalidParameter {
            parameter: &URL,
            problem: error.to_string(),
        })?;
        Ok(Self {
            url: url.map(str::to_string),
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn module_10_the_url_is_checked() {
        let parse = |url: &str| {
            let mut values = ParameterValues::default();
            values.set(&URL, url.to_string());
            OpenRouterParameters::parse(&values)
        };
        let url = "http://127.0.0.1:1";
        assert_eq!(parse(url).unwrap().url.as_deref(), Some(url));
        for url in ["", "x", "http://example.org"] {
            let error = parse(url).err().expect(url);
            assert!(std::ptr::eq(error.parameter, &raw const URL), "{url}");
        }
        let without = OpenRouterParameters::parse(&ParameterValues::default());
        assert!(without.unwrap().url.is_none());
    }
}
