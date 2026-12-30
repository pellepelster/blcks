//! Endpoints for the grocery lists. The module checks who sees and changes what (LIST-2).

pub(crate) mod categories;
pub(crate) mod changes;
pub(crate) mod items;
pub(crate) mod lists;
mod model;
pub(crate) mod photos;

use std::sync::Arc;

use aide::OperationInput;
use aide::openapi::{Operation, ReferenceOr, StatusCode as DescribedStatus};
use aide::transform::TransformOperation;
use axum::Json;
use axum::extract::rejection::JsonRejection;
use axum::extract::{FromRequest, FromRequestParts, RawPathParams, Request};
use axum::http::request::Parts;
use axum::http::{Method, StatusCode, header};
use axum::response::{IntoResponse, Response};
use blcks_endpoint::openapi::{Place, empty, parameter};
use blcks_endpoint::{
    ApiErrorResponse, Endpoint, Failure, PAGE_QUERY, PageResponse, Paged, Permission, Principal,
    QueryOf, language_of, page_of, texts as general,
};
use blcks_problem::{Language, Problem};
use schemars::JsonSchema;
use serde::Serialize;
use serde::de::DeserializeOwned;

use crate::GroceryModule;
use crate::constants::{ANY_STATUS, SUCCESS};
use crate::error::GroceryError;
use crate::texts::{self, Text};

/// Who sends a request, and in which language the answer is.
struct Caller {
    user: String,
    /// What the own settings belong to.
    account: Option<String>,
    language: Language,
}

impl Caller {
    fn of(parts: &Parts) -> Result<Self, Failure> {
        let language = language_of(&parts.headers);
        // Only missing if the request was not authenticated by mistake.
        let principal = parts.extensions.get::<Principal>();
        let principal = principal.ok_or_else(|| Failure::unexpected("there is no principal"))?;
        Ok(Self {
            user: principal.name.clone(),
            account: principal.account().map(str::to_string),
            language,
        })
    }
}

impl<S: Send + Sync> FromRequestParts<S> for Caller {
    type Rejection = Failure;

    async fn from_request_parts(parts: &mut Parts, _: &S) -> Result<Self, Failure> {
        Self::of(parts)
    }
}

impl OperationInput for Caller {}

fn failed(error: GroceryError) -> Failure {
    let new = |status, text: &'static Text| Failure::new(status, text);
    match error {
        GroceryError::NotFound => Failure::not_found(),
        GroceryError::Invalid(texts) => {
            Failure::of_values(texts.into_iter().map(Problem::from).collect())
        }
        GroceryError::Exists(text) | GroceryError::Full(text) | GroceryError::NoAi(text) => {
            new(StatusCode::CONFLICT, text)
        }
        GroceryError::NotOwner => new(StatusCode::FORBIDDEN, &texts::ONLY_OWNER_SHARES),
        // API-9
        GroceryError::Unknown(text) => new(StatusCode::UNPROCESSABLE_ENTITY, text),
        GroceryError::UnsupportedType => {
            new(StatusCode::UNSUPPORTED_MEDIA_TYPE, &texts::UNSUPPORTED_TYPE)
        }
        GroceryError::TooLarge => new(StatusCode::PAYLOAD_TOO_LARGE, &texts::TOO_LARGE_PHOTO),
        GroceryError::NoRoom(text) => new(StatusCode::INSUFFICIENT_STORAGE, text),
        GroceryError::Busy => Failure::unavailable().retry_after(1),
        GroceryError::TooManyDiscoveries => {
            new(StatusCode::TOO_MANY_REQUESTS, &texts::TOO_MANY_DISCOVERIES)
        }
        GroceryError::NotDiscovered(error) => {
            // It does not tell what was found.
            eprintln!("could not find the items in a photo: {error}");
            new(StatusCode::BAD_GATEWAY, &texts::DISCOVERY_FAILED)
        }
        GroceryError::Failed(error) => Failure::unexpected(error),
    }
}

/// The IDs in the path. There is nothing at a path with something else.
struct Ids<const COUNT: usize>([i64; COUNT]);

impl<S: Send + Sync, const COUNT: usize> FromRequestParts<S> for Ids<COUNT> {
    type Rejection = Failure;

    async fn from_request_parts(parts: &mut Parts, state: &S) -> Result<Self, Failure> {
        let ids = match RawPathParams::from_request_parts(parts, state).await {
            Ok(parameters) => {
                let ids = parameters.iter().map(|(_, value)| value.parse());
                ids.collect::<Result<Vec<i64>, _>>().ok()
            }
            Err(_) => None,
        };
        let ids = ids.and_then(|ids| ids.try_into().ok());
        ids.map(Self).ok_or_else(Failure::not_found)
    }
}

impl<const COUNT: usize> OperationInput for Ids<COUNT> {}

/// The content of a request, which is described as it is received.
struct Content<T>(T);

impl<S: Send + Sync, T: DeserializeOwned> FromRequest<S> for Content<T> {
    type Rejection = JsonRejection;

    async fn from_request(request: Request, state: &S) -> Result<Self, JsonRejection> {
        let Json(content) = Json::from_request(request, state).await?;
        Ok(Self(content))
    }
}

impl<T: JsonSchema> OperationInput for Content<T> {
    fn operation_input(context: &mut aide::generate::GenContext, operation: &mut Operation) {
        Json::<T>::operation_input(context, operation);
        // Everything else is described as it is sent, where nothing is optional.
        let settings = context.schema.settings().clone().for_deserialize();
        let mut schema = settings.into_generator().into_root_schema_for::<T>();
        schema.remove("$schema");
        let name = T::schema_name().to_string();
        (context.schema.definitions_mut()).insert(name, schema.to_value());
    }
}

type Answer = Result<Response, Failure>;

/// Describes an endpoint. All of them can fail in an unexpected way.
struct Description {
    summary: &'static str,
    /// The names of the IDs in the path, and what they belong to.
    ids: &'static [(&'static str, &'static str)],
    /// The names of what can be added to the path, their types and what they mean.
    query: &'static [(&'static str, &'static str, &'static str)],
    errors: &'static [(u16, &'static str)],
}

impl Description {
    const fn new(summary: &'static str) -> Self {
        Self {
            summary,
            ids: &[],
            query: &[],
            errors: &[],
        }
    }

    fn add_to(self, operation: TransformOperation<'_>) -> TransformOperation<'_> {
        let mut operation = operation.summary(self.summary);
        for (name, description) in self.ids {
            operation = parameter(operation, Place::Path, name, "integer", description);
        }
        for (name, kind, description) in self.query {
            operation = parameter(operation, Place::Query, name, kind, description);
        }
        for (status, description) in self.errors {
            operation = error_of(operation, *status, description);
        }
        if operation.inner_mut().request_body.is_some() {
            operation = error_of(operation, 413, "The content is too large.");
            operation = error_of(operation, 415, "The type of the content is not JSON.");
        }
        error_of(operation, 500, "An unexpected error.")
    }

    /// The endpoint answers with JSON.
    fn returns<T: JsonSchema + Serialize>(
        self,
        operation: TransformOperation<'_>,
        status: u16,
    ) -> TransformOperation<'_> {
        response::<T>(self.add_to(operation), status, SUCCESS)
    }

    /// The endpoint answers with nothing.
    fn returns_nothing(self, operation: TransformOperation<'_>) -> TransformOperation<'_> {
        empty::<204>(self.add_to(operation), SUCCESS)
    }
}

fn error_of<'a>(
    operation: TransformOperation<'a>,
    status: u16,
    description: &str,
) -> TransformOperation<'a> {
    response::<ApiErrorResponse>(operation, status, description)
}

fn response<'a, T: JsonSchema + Serialize>(
    operation: TransformOperation<'a>,
    status: u16,
    description: &str,
) -> TransformOperation<'a> {
    let mut operation = operation
        .response_with::<ANY_STATUS, Json<T>, _>(|response| response.description(description));
    let responses = &mut operation.inner_mut().responses;
    let responses = &mut responses.get_or_insert_default().responses;
    if let Some(response) = responses.shift_remove(&DescribedStatus::Code(ANY_STATUS)) {
        responses.insert(DescribedStatus::Code(status), response);
    }
    operation
}

/// Only tells the compiler the type of the answer.
fn answer(answer: impl Future<Output = Answer> + Send) -> impl Future<Output = Answer> + Send {
    answer
}

/// Creates a handler that knows the module.
macro_rules! with {
    ($module:ident, async |$($argument:pat_param in $kind:ty),*| $body:expr) => {{
        let $module = $module.clone();
        move |$($argument: $kind),*| answer(async move { $body })
    }};
}

use with;

#[cfg(test)]
mod tests {
    use serde_json::json;

    use super::model::{GroceryItemResponse, GroceryListResponse};
    use super::*;
    use crate::model::{Item, List, Time};

    #[test]
    fn api_10_the_json_does_not_depend_on_the_types_of_the_module() {
        let created_at = Time(1_793_260_800_007);
        let mut list = List {
            id: 1,
            name: "Food".to_string(),
            shared: true,
            mine: false,
            owner_deleted: false,
            items: 2,
            icon: None,
            created_at,
            updated_at: None,
        };
        let to_json = |list: &List| json!(GroceryListResponse::from(list.clone()));
        let mut expected = json!({
            "id": 1, "name": "Food", "shared": true, "mine": false, "items": 2, "icon": null,
            "createdAt": "2026-10-29T08:00:00.007Z", "updatedAt": null,
        });
        assert_eq!(to_json(&list), expected);
        list.owner_deleted = true;
        expected["ownerDeleted"] = json!(true);
        assert_eq!(to_json(&list), expected);

        let mut item = Item {
            id: 3,
            list_id: 1,
            name: "Milk".to_string(),
            amount: Some(1.5),
            unit: Some("l".to_string()),
            category_id: None,
            created_at: Time(0),
            updated_at: None,
            checked_at: None,
            photo_id: None,
        };
        let to_json = |item: &Item| json!(GroceryItemResponse::from(item.clone()));
        let mut expected = json!({
            "id": 3, "listId": 1, "name": "Milk", "amount": 1.5, "unit": "l", "categoryId": null,
            "createdAt": "1970-01-01T00:00:00.000Z", "updatedAt": null,
        });
        assert_eq!(to_json(&item), expected);
        (item.checked_at, item.photo_id) = (Some(created_at), Some(4));
        expected["checkedAt"] = json!("2026-10-29T08:00:00.007Z");
        expected["photoId"] = json!(4);
        assert_eq!(to_json(&item), expected);
    }

    #[test]
    fn tells_when_there_is_no_room_and_when_to_try_again() {
        for (error, status, retry_after) in [
            (GroceryError::NoRoom(&texts::NO_ROOM), 507, None),
            (GroceryError::Busy, 503, Some("1")),
        ] {
            let response = failed(error).into_response();
            assert_eq!(response.status().as_u16(), status);
            let header = response.headers().get(header::RETRY_AFTER);
            assert_eq!(header.map(|value| value.to_str().unwrap()), retry_after);
        }
    }
}
