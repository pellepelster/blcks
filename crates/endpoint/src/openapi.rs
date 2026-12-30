//! Describes what endpoints have in common as OpenAPI.

use aide::openapi::{
    Parameter, ParameterData, ParameterSchemaOrContent, PathStyle, QueryStyle, ReferenceOr,
    SchemaObject, StatusCode,
};
use aide::transform::{TransformOperation, TransformResponse};
use axum::Json;
use schemars::{JsonSchema, Schema, json_schema};

use crate::failure::ApiErrorResponse;

/// The name of the security scheme.
pub const TOKEN: &str = "token";

/// Known because all endpoints with a token have errors.
pub fn errors() -> Schema {
    Schema::new_ref(format!(
        "#/components/schemas/{}",
        ApiErrorResponse::schema_name()
    ))
}

/// The error of the token has the same status as a module that does not work (API-1).
pub fn or_errors<T>(mut response: TransformResponse<'_, T>) -> TransformResponse<'_, T> {
    for content in response.inner().content.values_mut() {
        if let Some(schema) = content.schema.take() {
            let either = json_schema!({ "anyOf": [schema.json_schema, errors()] });
            content.schema = Some(object(either));
        }
    }
    response
}

/// A part of the path, which is a text.
pub fn path_parameter<'a>(
    operation: TransformOperation<'a>,
    name: &str,
    description: &str,
) -> TransformOperation<'a> {
    parameter(operation, Place::Path, name, "string", description)
}

/// Where a parameter is.
#[derive(Clone, Copy, PartialEq)]
pub enum Place {
    Path,
    /// After the question mark, and optional.
    Query,
}

/// The type is the one of JSON, e.g. `integer`.
pub fn parameter<'a>(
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

pub fn object(json_schema: Schema) -> SchemaObject {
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
pub fn empty<'a, const STATUS: u16>(
    operation: TransformOperation<'a>,
    description: &str,
) -> TransformOperation<'a> {
    operation.response_with::<STATUS, (), _>(|response| response.description(description))
}

/// The errors of all endpoints that get JSON. `wrong` tells which values are not accepted.
pub fn json_errors<'a>(
    mut operation: TransformOperation<'a>,
    wrong: &str,
) -> TransformOperation<'a> {
    operation = error::<400>(operation, &format!("The content is malformed, or {wrong}"));
    operation = error::<413>(operation, "The content is too large.");
    error::<415>(operation, "The type of the content is not JSON.")
}

pub fn unexpected_error(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    error::<500>(operation, "An unexpected error.")
}

/// Describes everything that is wrong (API-1).
pub fn error<'a, const STATUS: u16>(
    operation: TransformOperation<'a>,
    description: &str,
) -> TransformOperation<'a> {
    operation.response_with::<STATUS, Json<ApiErrorResponse>, _>(|response| {
        response.description(description)
    })
}

/// A response with a text.
pub fn text<'a, const STATUS: u16>(
    operation: TransformOperation<'a>,
    description: &str,
) -> TransformOperation<'a> {
    operation.response_with::<STATUS, String, _>(|response| response.description(description))
}
