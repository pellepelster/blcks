//! Describes all endpoints as OpenAPI.

use std::collections::BTreeSet;
use std::sync::Arc;

use aide::axum::ApiRouter;
use aide::generate::in_context;
use aide::openapi::{
    MediaType, OpenApi, Operation, Parameter, ParameterData, ParameterSchemaOrContent, PathStyle,
    QueryStyle, ReferenceOr, Response, SchemaObject, SecurityScheme, StatusCode,
};
use aide::transform::{TransformOperation, TransformResponse};
use axum::Json;
use blcks_module::{Module, module_key};
use schemars::generate::SchemaSettings;
use schemars::{JsonSchema, Schema, json_schema};
use serde_json::Value;

use crate::endpoints::{Endpoints, HealthStatusResponse, ModuleHealthResponse, NodeResponse};
use crate::failure::ApiErrorResponse;

const TOKEN: &str = "token";

/// Has to be called before the endpoints are created, because their types are collected for the
/// current thread.
pub(crate) fn begin() {
    let settings = SchemaSettings::draft2020_12().with(|settings| {
        settings.definitions_path = "#/components/schemas/".into();
        settings.meta_schema = None;
    });
    // Values that can be null are always sent, so they are required.
    let generator = settings.for_serialize().into_generator();
    in_context(|context| context.schema = generator);
}

pub(crate) fn finish(endpoints: Endpoints, modules: &[Arc<dyn Module>]) -> OpenApi {
    let can_be_off = endpoints.protected.iter();
    let can_be_off = can_be_off.filter(|endpoint| endpoint.only_while_on.is_some());
    let can_be_off: BTreeSet<_> = can_be_off
        .map(|endpoint| format!("/v1{}", endpoint.path))
        .collect();
    let protected =
        (endpoints.protected.into_iter()).map(|endpoint| (endpoint.path, endpoint.handler));
    let public = (endpoints.public.into_iter()).map(|endpoint| (endpoint.path, endpoint.handler));
    let router = protected
        .chain(public)
        .fold(ApiRouter::new(), |router, (path, handler)| {
            router.api_route(&path, handler)
        });
    let mut openapi = OpenApi::default();
    let _ = ApiRouter::new()
        .nest("/v1", router)
        .finish_api_with(&mut openapi, |api| {
            let scheme = SecurityScheme::Http {
                scheme: "bearer".to_string(),
                bearer_format: None,
                description: Some("From one of the logins, or the admin token itself.".to_string()),
                extensions: Default::default(),
            };
            api.title("blcks")
                .description("The API of a node. Other machines can only reach it with HTTPS, while this is turned on.")
                .version("v1")
                .security_scheme(TOKEN, scheme)
        });
    let keys: Vec<_> = modules.iter().map(|module| module_key(&**module)).collect();
    describe_known_modules(&mut openapi, &keys);
    let paths = openapi.paths.iter_mut().flat_map(|paths| &mut paths.paths);
    for (name, path) in paths {
        let Some(path) = path.as_item_mut() else {
            continue;
        };
        let operations = [
            &mut path.get,
            &mut path.put,
            &mut path.post,
            &mut path.delete,
        ];
        for operation in operations.into_iter().flatten() {
            if can_be_off.contains(name) {
                add_turned_off(operation);
            }
            complete(operation);
        }
    }
    openapi
}

/// Collects the description of the health of a module, whose details are different for each one.
pub(crate) fn add_module_health(module: &dyn Module) {
    in_context(|context| {
        let generator = &mut context.schema;
        let mut details = vec![module.details_schema(generator)];
        let status = generator.subschema_for::<HealthStatusResponse>();
        // MODULE-8
        let enabled = if module.enabled_setting().is_some() {
            details
                .push(json_schema!({ "type": "null", "description": "The module is turned off." }));
            json_schema!({
                "type": ["boolean", "null"],
                "description": "Whether the module is turned on, null if this is not known.",
            })
        } else {
            json_schema!({ "type": "null", "description": "The module can not be turned off." })
        };
        details.push(json_schema!({
            "type": "string",
            "description": "Why the module did not tell its health.",
        }));
        let schema = json_schema!({
            "type": "object",
            "properties": {
                "name": { "type": "string" },
                "enabled": enabled,
                "status": status,
                "details": {
                    "anyOf": details,
                },
            },
            "required": ["name", "enabled", "status", "details"],
        });
        let name = module_health_name(&module_key(module));
        generator.definitions_mut().insert(name, schema.to_value());
    });
}

fn module_health_name(key: &str) -> String {
    format!("{key}.{}", ModuleHealthResponse::schema_name())
}

fn module_health(key: &str) -> Schema {
    Schema::new_ref(format!("#/components/schemas/{}", module_health_name(key)))
}

/// The health of a module, which `add_module_health` was called for.
pub(crate) fn module_health_response<'a, const STATUS: u16>(
    operation: TransformOperation<'a>,
    key: &str,
    description: &str,
) -> TransformOperation<'a> {
    operation.response_with::<STATUS, Json<ModuleHealthResponse>, _>(|mut response| {
        for content in response.inner().content.values_mut() {
            content.schema = Some(object(module_health(key)));
        }
        let response = response.description(description);
        if STATUS == 503 {
            or_errors(response)
        } else {
            response
        }
    })
}

/// Other nodes can have modules that this one does not know, so these can have any details.
fn describe_known_modules(openapi: &mut OpenApi, keys: &[String]) {
    let schemas = &mut openapi.components.get_or_insert_default().schemas;
    let node = schemas
        .get_mut(&*NodeResponse::schema_name())
        .expect("it is part of the health");
    let properties = node.json_schema.ensure_object().get_mut("properties");
    let modules = properties.and_then(|properties| properties.get_mut("modules"));
    let modules = modules
        .and_then(Value::as_object_mut)
        .expect("it has modules");
    let known = keys
        .iter()
        .map(|key| (key.clone(), module_health(key).to_value()));
    modules.insert("properties".to_string(), Value::Object(known.collect()));
}

/// Not known when the endpoint is described. It keeps its own reason for the same status.
fn add_turned_off(operation: &mut Operation) {
    let responses = &mut operation.responses.get_or_insert_default().responses;
    let reason = "The module is turned off.";
    let new = || {
        let content = MediaType {
            schema: Some(object(errors())),
            ..MediaType::default()
        };
        ReferenceOr::Item(Response {
            description: reason.to_string(),
            content: [("application/json".to_string(), content)].into(),
            ..Response::default()
        })
    };
    let response = responses.entry(StatusCode::Code(409)).or_insert_with(new);
    if let Some(response) = response.as_item_mut()
        && response.description != reason
    {
        response.description = format!("{reason} {}", response.description);
    }
}

/// Known because all endpoints with a token have errors.
fn errors() -> Schema {
    Schema::new_ref(format!(
        "#/components/schemas/{}",
        ApiErrorResponse::schema_name()
    ))
}

/// The error of the token has the same status as a module that does not work (API-1).
pub(crate) fn or_errors<T>(mut response: TransformResponse<'_, T>) -> TransformResponse<'_, T> {
    for content in response.inner().content.values_mut() {
        if let Some(schema) = content.schema.take() {
            let either = json_schema!({ "anyOf": [schema.json_schema, errors()] });
            content.schema = Some(object(either));
        }
    }
    response
}

/// Adds what `aide` leaves out.
fn complete(operation: &mut Operation) {
    let text = |content: &mut MediaType| {
        content
            .schema
            .get_or_insert_with(|| object(json_schema!({ "type": "string" })));
    };
    let request = operation
        .request_body
        .as_mut()
        .and_then(ReferenceOr::as_item_mut);
    (request
        .into_iter()
        .flat_map(|request| request.content.values_mut()))
    .for_each(text);
    if let Some(responses) = &mut operation.responses {
        let all = responses.responses.values_mut();
        let all = all.filter_map(ReferenceOr::as_item_mut);
        all.flat_map(|response| response.content.values_mut())
            .for_each(text);
        responses
            .responses
            .sort_by_key(|status, _| status.to_string());
    }
}

/// A part of the path, which is a text.
pub(crate) fn path_parameter<'a>(
    operation: TransformOperation<'a>,
    name: &str,
    description: &str,
) -> TransformOperation<'a> {
    parameter(operation, Place::Path, name, "string", description)
}

/// Where a parameter is.
#[derive(Clone, Copy, PartialEq)]
pub(crate) enum Place {
    Path,
    /// After the question mark, and optional.
    Query,
}

/// The type is the one of JSON, e.g. `integer`.
pub(crate) fn parameter<'a>(
    mut operation: TransformOperation<'a>,
    place: Place,
    name: &str,
    json_type: &str,
    description: &str,
) -> TransformOperation<'a> {
    let parameter_data = ParameterData {
        name: name.to_string(),
        description: Some(description.to_string()),
        required: place == Place::Path,
        deprecated: None,
        format: ParameterSchemaOrContent::Schema(object(json_schema!({ "type": json_type }))),
        example: None,
        examples: Default::default(),
        explode: None,
        extensions: Default::default(),
    };
    let parameter = match place {
        Place::Path => Parameter::Path {
            parameter_data,
            style: PathStyle::Simple,
        },
        Place::Query => Parameter::Query {
            parameter_data,
            allow_reserved: false,
            style: QueryStyle::Form,
            allow_empty_value: None,
        },
    };
    operation
        .inner_mut()
        .parameters
        .push(ReferenceOr::Item(parameter));
    operation
}

fn object(json_schema: Schema) -> SchemaObject {
    SchemaObject {
        json_schema,
        external_docs: None,
        example: None,
    }
}

/// What all endpoints have in common that need a token.
pub(crate) fn protected(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let mut operation = error::<401>(operation, "The token is missing, or not accepted.");
    // An endpoint can have its own reason for the same status, and then also describes the content.
    let is_new = |operation: &mut TransformOperation<'_>, status| {
        let responses = operation.inner_mut().responses.get_or_insert_default();
        !responses.responses.contains_key(&StatusCode::Code(status))
    };
    if is_new(&mut operation, 403) {
        let reason = "The token does not have the permission for this.";
        operation = error::<403>(operation, reason);
    }
    if is_new(&mut operation, 503) {
        operation = error::<503>(operation, "The token can not be checked right now.");
    }
    operation.security_requirement(TOKEN)
}

/// A response without content.
pub(crate) fn empty<'a, const STATUS: u16>(
    operation: TransformOperation<'a>,
    description: &str,
) -> TransformOperation<'a> {
    operation.response_with::<STATUS, (), _>(|response| response.description(description))
}

/// The errors of all endpoints that get JSON. `wrong` tells which values are not accepted.
pub(crate) fn json_errors<'a>(
    mut operation: TransformOperation<'a>,
    wrong: &str,
) -> TransformOperation<'a> {
    operation = error::<400>(operation, &format!("The content is malformed, or {wrong}"));
    operation = error::<413>(operation, "The content is too large.");
    error::<415>(operation, "The type of the content is not JSON.")
}

pub(crate) fn unexpected_error(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    error::<500>(operation, "An unexpected error.")
}

/// Describes everything that is wrong (API-1).
pub(crate) fn error<'a, const STATUS: u16>(
    operation: TransformOperation<'a>,
    description: &str,
) -> TransformOperation<'a> {
    operation.response_with::<STATUS, Json<ApiErrorResponse>, _>(|response| {
        response.description(description)
    })
}

/// A response with a text.
pub(crate) fn text<'a, const STATUS: u16>(
    operation: TransformOperation<'a>,
    description: &str,
) -> TransformOperation<'a> {
    operation.response_with::<STATUS, String, _>(|response| response.description(description))
}
