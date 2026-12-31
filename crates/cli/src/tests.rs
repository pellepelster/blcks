//! Compares the CLI with the description of the API, so that a change of the API is noticed here.

use schemars::{JsonSchema, SchemaGenerator};
use serde_json::Value;

use super::*;
use crate::constants::{
    CONFIGURATIONS_PATH, HEALTH_PATH, KEYS_PATH, SESSION_PATH, STATUS_PATH, USERS_PATH,
};
use crate::model::{
    AcmeDetails, ApiErrors, ClusterHealth, ClusterStatus, Configuration, NewUser, NewValues,
    Session, User, Values,
};

fn openapi() -> Value {
    serde_json::from_str(include_str!("../../../openapi.json")).unwrap()
}

#[test]
fn the_parameters_are_valid() {
    Args::command().debug_assert();
    assert!(parse_path("/v1/logins").is_ok());
    for wrong in ["v1/logins", "/console/", "@example.org/v1/"] {
        assert!(parse_path(wrong).is_err(), "{wrong}");
    }
    assert_eq!(parse_method("put"), Ok(Method::PUT));
    assert!(parse_method("connect").is_err());
}

#[test]
fn cli_1_commands_follow_the_path_of_the_module() {
    ModuleArgs::command().debug_assert();
    let parse = |text: &str| {
        let words: Vec<_> = text.split(' ').map(str::to_string).collect();
        parse_module(&words)
    };
    for (text, expected) in [
        ("grocery enable", "grocery"),
        ("login email disable", "login/email"),
        ("grocery other health --json", "grocery/other"),
        // Also a module, because it is at the start.
        ("config config", "config"),
    ] {
        let (path, args) = parse(text).unwrap();
        assert_eq!(path, expected);
        assert_eq!(args.json, text.ends_with("--json"));
    }
    // A value can have the name of a command.
    let (path, args) = parse("mail config health enable=true").unwrap();
    let ModuleCommand::Config { values } = args.command else {
        panic!("it is a different command");
    };
    assert_eq!((path.as_str(), values.len()), ("mail", 2));
    for wrong in ["mail", "mail unknown", "mail enable now"] {
        assert!(parse(wrong).is_err(), "{wrong}");
    }
    // Modules with own commands also have the ones of all modules.
    for (text, expected) in [
        ("acme enable", "acme"),
        ("users health", "users"),
        ("cluster health", "cluster"),
    ] {
        let args = Args::try_parse_from(std::iter::once("cli").chain(text.split(' '))).unwrap();
        let words = match args.command {
            Command::Acme(AcmeCommand::Module(words)) => with_type("acme", words),
            Command::Users(UsersCommand::Module(words)) => with_type("users", words),
            Command::Cluster(ClusterCommand::Module(words)) => with_type("cluster", words),
            _ => panic!("{text}"),
        };
        assert_eq!(parse_module(&words).unwrap().0, expected);
    }
}

#[test]
fn the_api_has_all_endpoints() {
    let openapi = openapi();
    for (path, methods) in [
        (SESSION_PATH.to_string(), &["get"][..]),
        (HEALTH_PATH.to_string(), &["get"]),
        (STATUS_PATH.to_string(), &["get"]),
        (USERS_PATH.to_string(), &["get", "post"]),
        (format!("{USERS_PATH}/{{id}}"), &["delete"]),
        (format!("{USERS_PATH}/{{id}}/sign-out"), &["post"]),
        (CONFIGURATIONS_PATH.to_string(), &["get"]),
        ("/v1/mail/admin/configuration".to_string(), &["get", "put"]),
        ("/v1/mail/admin/health".to_string(), &["get"]),
        (format!("{KEYS_PATH}/{{key}}"), &["get", "put", "delete"]),
    ] {
        for method in methods {
            assert!(
                openapi["paths"][&path][method].is_object(),
                "{method} {path}"
            );
        }
    }
}

/// Follows references, also through `anyOf` with null.
fn resolve<'a>(root: &'a Value, definitions: &str, mut schema: &'a Value) -> &'a Value {
    loop {
        if let Some(name) = schema["$ref"].as_str() {
            let name = name.rsplit('/').next().unwrap();
            schema = root.pointer(definitions).unwrap().get(name).unwrap();
        } else if let Some([first, null]) = schema["anyOf"].as_array().map(Vec::as_slice)
            && null["type"] == "null"
        {
            schema = first;
        } else {
            return schema;
        }
    }
}

/// Whether null is possible, and all other types.
fn types_of(schema: &Value) -> Vec<&str> {
    let types = match &schema["type"] {
        Value::Array(types) => types.iter().filter_map(Value::as_str).collect(),
        Value::String(name) => vec![name.as_str()],
        // Texts with descriptions.
        _ if schema["oneOf"][0]["type"] == "string" => vec!["string"],
        _ => Vec::new(),
    };
    types.into_iter().filter(|name| *name != "null").collect()
}

struct Schemas {
    own: Value,
    api: Value,
}

impl Schemas {
    /// Everything that the CLI knows has to be in the API, with the same type.
    fn compare(&self, own: &Value, api: &Value, at: &str) {
        let own = resolve(&self.own, "/definitions", own);
        let api = resolve(&self.api, "/components/schemas", api);
        let types = types_of(own);
        if !types.is_empty() {
            assert_eq!(types, types_of(api), "{at}");
        }
        if own["items"].is_object() {
            self.compare(&own["items"], &api["items"], &format!("{at}[]"));
        }
        if own["additionalProperties"].is_object() {
            self.compare(
                &own["additionalProperties"],
                &api["additionalProperties"],
                &format!("{at}{{}}"),
            );
        }
        for (index, part) in own["oneOf"].as_array().into_iter().flatten().enumerate() {
            let tag = &part["properties"]["type"]["const"];
            let parts = api["oneOf"].as_array().unwrap();
            let same = parts
                .iter()
                .find(|other| other["properties"]["type"]["const"] == *tag);
            self.compare_properties(part, same.unwrap(), &format!("{at}|{index}"));
        }
        self.compare_properties(own, api, at);
    }

    fn compare_properties(&self, own: &Value, api: &Value, at: &str) {
        let required = |schema: &Value, name: &str| {
            let names = schema["required"].as_array();
            names.is_some_and(|names| names.iter().any(|other| other == name))
        };
        for (name, property) in own["properties"].as_object().into_iter().flatten() {
            let at = format!("{at}.{name}");
            let described = &api["properties"][name];
            assert!(described.is_object(), "the API does not have {at}");
            assert!(
                !required(own, name) || required(api, name),
                "{at} can be missing"
            );
            self.compare(property, described, &at);
        }
    }
}

fn check<T: JsonSchema>(api: &Value, schema: &str) {
    let own = serde_json::to_value(SchemaGenerator::default().into_root_schema_for::<T>()).unwrap();
    // Newer versions of JSON Schema have another name for them.
    let mut text = own.to_string().replace("#/$defs/", "#/definitions/");
    text = text.replace("\"$defs\":", "\"definitions\":");
    let schemas = Schemas {
        own: serde_json::from_str(&text).unwrap(),
        api: api.clone(),
    };
    let described = &api["components"]["schemas"][schema];
    assert!(described.is_object(), "{schema}");
    schemas.compare(&schemas.own, described, schema);
}

#[test]
fn the_types_are_the_ones_of_the_api() {
    let api = openapi();
    check::<ApiErrors>(&api, "ApiErrorResponse");
    check::<Session>(&api, "SessionResponse");
    check::<ClusterHealth>(&api, "ClusterHealthResponse");
    check::<ClusterStatus>(&api, "ClusterStatusResponse");
    check::<User>(&api, "UserResponse");
    check::<Configuration>(&api, "ConfigurationResponse");
    check::<Values>(&api, "SettingsResponse");
    check::<AcmeDetails>(&api, "AcmeDetails");
    check::<NewUser>(&api, "UserRequest");
    check::<NewValues>(&api, "SettingsRequest");
}

#[test]
#[should_panic(expected = "the API does not have")]
fn notices_a_different_type() {
    check::<User>(&openapi(), "SessionResponse");
}
