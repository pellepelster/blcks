//! Describes all endpoints as OpenAPI.

use aide::axum::ApiRouter;
use aide::generate::in_context;
use aide::openapi::{
    MediaType, OpenApi, Operation, Parameter, ParameterData, ParameterSchemaOrContent, PathStyle,
    ReferenceOr, SchemaObject, SecurityScheme, StatusCode,
};
use aide::transform::TransformOperation;
use schemars::generate::SchemaSettings;
use schemars::{Schema, json_schema};

use crate::endpoints::Endpoints;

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

pub(crate) fn finish(endpoints: Endpoints) -> OpenApi {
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
                .description("The API of a node. It can only be reached from the same machine.")
                .version("v1")
                .security_scheme(TOKEN, scheme)
        });
    let paths = openapi
        .paths
        .iter_mut()
        .flat_map(|paths| paths.paths.values_mut());
    for path in paths.filter_map(ReferenceOr::as_item_mut) {
        let operations = [
            &mut path.get,
            &mut path.put,
            &mut path.post,
            &mut path.delete,
        ];
        operations.into_iter().flatten().for_each(complete);
    }
    openapi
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
    mut operation: TransformOperation<'a>,
    name: &str,
    description: &str,
) -> TransformOperation<'a> {
    let parameter = Parameter::Path {
        parameter_data: ParameterData {
            name: name.to_string(),
            description: Some(description.to_string()),
            required: true,
            deprecated: None,
            format: ParameterSchemaOrContent::Schema(object(json_schema!({ "type": "string" }))),
            example: None,
            examples: Default::default(),
            explode: None,
            extensions: Default::default(),
        },
        style: PathStyle::Simple,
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
    let mut operation = empty::<401>(operation, "The token is missing, or not accepted.");
    operation = empty::<403>(
        operation,
        "The token does not have the permission for this.",
    );
    let unavailable = StatusCode::Code(503);
    let responses = operation.inner_mut().responses.get_or_insert_default();
    if !responses.responses.contains_key(&unavailable) {
        operation = empty::<503>(operation, "The token can not be checked right now.");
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

/// A response with a text, e.g. the reason of an error.
pub(crate) fn text<'a, const STATUS: u16>(
    operation: TransformOperation<'a>,
    description: &str,
) -> TransformOperation<'a> {
    operation.response_with::<STATUS, String, _>(|response| response.description(description))
}
