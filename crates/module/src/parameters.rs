//! What can be set on the command line for the modules of one node (MODULE-10). Independent of how it is parsed.

use std::collections::BTreeMap;

use blcks_settings::SettingName;

use crate::ModuleType;

/// A value of one node. Never secret, because other processes can see it.
#[derive(Debug)]
pub struct Parameter {
    name: SettingName,
    /// What the value is, in capitals, e.g. `URL`.
    pub value_name: &'static str,
    pub description: &'static str,
    /// Works everywhere, but the help does not show it.
    pub only_for_tests: bool,
}

impl Parameter {
    /// The name does not contain the type of the module. Panics if it does not have the form of an ID
    /// (NAMING-1), so it does not compile if it is used for a constant.
    pub const fn new(
        name: &'static str,
        value_name: &'static str,
        description: &'static str,
    ) -> Self {
        Self {
            name: SettingName::new(name),
            value_name,
            description,
            only_for_tests: false,
        }
    }

    #[must_use]
    pub const fn only_for_tests(mut self) -> Self {
        self.only_for_tests = true;
        self
    }

    /// Its name on the command line, without the dashes at the start.
    pub fn full_name(&self, module_type: ModuleType) -> String {
        format!("{module_type}-{}", self.name)
    }
}

/// What was set for the parameters of one module.
#[derive(Default)]
pub struct ParameterValues(BTreeMap<SettingName, String>);

impl ParameterValues {
    pub fn set(&mut self, parameter: &Parameter, value: String) {
        self.0.insert(parameter.name.clone(), value);
    }

    pub fn get(&self, parameter: &Parameter) -> Option<&str> {
        self.0.get(&parameter.name).map(String::as_str)
    }
}

/// A parameter, and what is wrong with its value.
#[derive(Debug)]
pub struct InvalidParameter {
    pub parameter: &'static Parameter,
    pub problem: String,
}

/// The parameters of a kind of module (MODULE-10). They are read before there is a module.
pub trait ModuleParameters: Sized {
    const MODULE_TYPE: ModuleType;
    /// In the order in which the help shows them.
    const PARAMETERS: &'static [&'static Parameter];

    /// Checks all that can be checked before the node starts.
    fn parse(values: &ParameterValues) -> Result<Self, InvalidParameter>;
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn module_10_the_full_name_starts_with_the_type_of_the_module() {
        static URL: Parameter = Parameter::new("url", "URL", "");
        static OTHER: Parameter = Parameter::new("other", "TEXT", "").only_for_tests();
        assert_eq!(URL.full_name(ModuleType::new("first")), "first-url");
        assert_eq!(URL.full_name(ModuleType::new("second")), "second-url");
        assert!(!URL.only_for_tests && OTHER.only_for_tests);

        let mut values = ParameterValues::default();
        values.set(&URL, "a".to_string());
        assert_eq!((values.get(&URL), values.get(&OTHER)), (Some("a"), None));
    }
}
