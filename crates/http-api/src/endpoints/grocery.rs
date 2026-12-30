//! Endpoints for the grocery lists. The module checks who sees and changes what (LIST-2).

mod changes;
mod model;
mod photos;

use std::sync::Arc;

use aide::OperationInput;
use aide::openapi::{Operation, ReferenceOr, StatusCode as DescribedStatus};
use aide::transform::TransformOperation;
use axum::Json;
use axum::extract::rejection::JsonRejection;
use axum::extract::{FromRequest, FromRequestParts, Query, RawPathParams, Request};
use axum::http::request::Parts;
use axum::http::{Method, StatusCode, header};
use axum::response::{IntoResponse, Response};
use blcks_authentication::{Permission, Principal};
use blcks_module_grocery::texts::{self, Text};
use blcks_module_grocery::{GroceryError, GroceryModule, MAX_LIMIT, Page, PageRequest};
use blcks_problem::{Language, Problem};
use schemars::JsonSchema;
use serde::Serialize;
use serde::de::DeserializeOwned;

use self::model::{
    GroceryCategoryOrderRequest, GroceryCategoryRequest, GroceryCategoryResponse,
    GroceryItemCategoryRequest, GroceryItemRequest, GroceryItemResponse, GroceryListRequest,
    GroceryListResponse, GroceryNewItemRequest, GroceryOwnerRequest, GrocerySuggestionResponse,
    ItemsQueryRequest, PageQueryRequest, PageResponse, SuggestionsQueryRequest,
};
use super::Endpoints;
use crate::ApiState;
use crate::failure::{ApiErrorResponse, Failure, language_of};
use crate::gate::Endpoint;
use crate::openapi::{Place, empty, parameter};
use crate::texts as general;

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

/// Which part of a list is requested.
struct Paged(PageRequest);

impl<S: Send + Sync> FromRequestParts<S> for Paged {
    type Rejection = Failure;

    async fn from_request_parts(parts: &mut Parts, state: &S) -> Result<Self, Failure> {
        let QueryOf(raw) = QueryOf::<PageQueryRequest>::from_request_parts(parts, state).await?;
        let mut page = PageRequest::default();
        let mut errors = Vec::new();
        match raw.offset.map(|offset| offset.parse()) {
            None => {}
            Some(Ok(offset)) if offset >= 0 => page.offset = offset,
            Some(_) => errors.push(Problem::from(&general::INVALID_OFFSET)),
        }
        match raw.limit.map(|limit| limit.parse()) {
            None => {}
            Some(Ok(limit)) if (1..=MAX_LIMIT).contains(&limit) => page.limit = limit,
            Some(_) => errors.push(Problem::from(&general::INVALID_LIMIT).with(MAX_LIMIT)),
        }
        if errors.is_empty() {
            return Ok(Self(page));
        }
        Err(Failure::of_values(errors))
    }
}

impl OperationInput for Paged {}

/// The part of the path after the question mark.
struct QueryOf<T>(T);

impl<S: Send + Sync, T: DeserializeOwned> FromRequestParts<S> for QueryOf<T> {
    type Rejection = Failure;

    async fn from_request_parts(parts: &mut Parts, _: &S) -> Result<Self, Failure> {
        let query = Query::try_from_uri(&parts.uri);
        query
            .map(|Query(query)| Self(query))
            .map_err(|_| malformed())
    }
}

impl<T> OperationInput for QueryOf<T> {}

fn malformed() -> Failure {
    Failure::new(StatusCode::BAD_REQUEST, &general::MALFORMED_REQUEST)
}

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

const PAGE: [(&str, &str, &str); 2] = [
    (
        "offset",
        "integer",
        "Where the page starts in the whole list, 0 by default.",
    ),
    (
        "limit",
        "integer",
        "How many entries the page has at most, 50 by default and 100 at most.",
    ),
];
const LIST: (&str, &str) = ("id", "The ID of the list.");
const ITEM: (&str, &str) = ("id", "The ID of the item.");
const NO_LIST: (u16, &str) = (404, "The user sees no such list.");
const NO_ITEM: (u16, &str) = (404, "The user sees no such item.");
const NO_ROOM: (u16, &str) = (507, "The disk of the node is almost full.");
const NO_PAGE: (u16, &str) = (400, "The page is not valid.");
const UNKNOWN_CATEGORY: (u16, &str) = (422, "The category does not belong to the list.");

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

const SUCCESS: &str = "It worked.";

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
    // The status has to be known before, so it is set afterwards.
    const ANY: u16 = 299;
    let mut operation =
        operation.response_with::<ANY, Json<T>, _>(|response| response.description(description));
    let responses = &mut operation.inner_mut().responses;
    let responses = &mut responses.get_or_insert_default().responses;
    if let Some(response) = responses.shift_remove(&DescribedStatus::Code(ANY)) {
        responses.insert(DescribedStatus::Code(status), response);
    }
    operation
}

impl Endpoints {
    pub(super) fn of_the_grocery_lists(module: &Arc<GroceryModule>) -> Self {
        let mut all = Self::default();
        all.protected.extend(lists(module));
        all.protected.extend(categories(module));
        all.protected.extend(items(module));
        all.protected.extend(photos::endpoints(module));
        all.protected.push(changes::endpoint(module));
        all
    }
}

fn page_of<T, R: From<T>>(page: Page<T>) -> PageResponse<R> {
    page.into()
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

const READ: Permission = Permission::ListsRead;
const WRITE: Permission = Permission::ListsWrite;

type GroceryEndpoint = Endpoint<Arc<ApiState>>;

fn lists(module: &Arc<GroceryModule>) -> Vec<GroceryEndpoint> {
    const ALL: &str = "/lists";
    const ONE: &str = "/lists/{id}";
    const OWNER: &str = "/lists/{id}/owner";
    const INVALID: (u16, &str) = (400, "The name or the icon is not valid, or the request is.");
    let read_all = with!(module, async |caller in Caller, Paged(page) in Paged| {
        let lists = module.lists(&caller.user, caller.language, page).await;
        Ok(Json(page_of::<_, GroceryListResponse>(lists.map_err(failed)?)).into_response())
    });
    let add = with!(module, async |caller in Caller, Content(values) in Content<GroceryListRequest>| {
        let list = module.add_list(&caller.user, values.into(), caller.language).await;
        Ok((StatusCode::CREATED, Json(GroceryListResponse::from(list.map_err(failed)?))).into_response())
    });
    let read = with!(module, async |caller in Caller, Ids([id]) in Ids<1>| {
        let list = module.list(&caller.user, id).await;
        Ok(Json(GroceryListResponse::from(list.map_err(failed)?)).into_response())
    });
    let change = with!(module, async |
        caller in Caller, Ids([id]) in Ids<1>, Content(values) in Content<GroceryListRequest>
    | {
        let list = module.change_list(&caller.user, id, values.into()).await;
        Ok(Json(GroceryListResponse::from(list.map_err(failed)?)).into_response())
    });
    let delete = with!(module, async |caller in Caller, Ids([id]) in Ids<1>| {
        let deleted = module.delete_list(&caller.user, id).await;
        deleted.map_err(failed)?;
        Ok(StatusCode::NO_CONTENT.into_response())
    });
    let set_owner = with!(module, async |
        caller in Caller, Ids([id]) in Ids<1>, Content(new) in Content<GroceryOwnerRequest>
    | {
        let list = module.set_owner(&caller.user, id, &new.owner).await;
        Ok(Json(GroceryListResponse::from(list.map_err(failed)?)).into_response())
    });
    vec![
        Endpoint::new(
            Method::PUT,
            OWNER,
            Permission::ListsAssign,
            set_owner,
            |operation| {
                Description {
                ids: &[LIST],
                errors: &[
                    (400, "The request is not valid."),
                    (404, "There is no such shared list."),
                    (409, "The owner was not deleted, or the new owner has too many lists or one with this name."),
                    (422, "There is no such user."),
                ],
                ..Description::new(
                    "Makes another user the owner of a shared list whose owner was deleted. Only for \
                     administrators",
                )
            }
            .returns::<GroceryListResponse>(operation, 200)
            },
        ),
        Endpoint::new(Method::GET, ALL, READ, read_all, |operation| {
            let summary =
                "The lists of the user, and those that others share. Who never had one gets one";
            Description {
                query: &PAGE,
                errors: &[NO_PAGE],
                ..Description::new(summary)
            }
            .returns::<PageResponse<GroceryListResponse>>(operation, 200)
        }),
        Endpoint::new(Method::POST, ALL, WRITE, add, |operation| {
            Description {
                errors: &[
                    INVALID,
                    (
                        409,
                        "The user has too many lists, or another one with this name.",
                    ),
                    NO_ROOM,
                ],
                ..Description::new("Adds a list, with default categories")
            }
            .returns::<GroceryListResponse>(operation, 201)
        }),
        Endpoint::new(Method::GET, ONE, READ, read, |operation| {
            Description {
                ids: &[LIST],
                errors: &[NO_LIST],
                ..Description::new("A list")
            }
            .returns::<GroceryListResponse>(operation, 200)
        }),
        Endpoint::new(Method::PUT, ONE, WRITE, change, |operation| {
            Description {
                ids: &[LIST],
                errors: &[
                    INVALID,
                    (403, "Only the owner can rename or share the list."),
                    NO_LIST,
                    (409, "The owner has another list with this name."),
                ],
                ..Description::new("Changes a list. Only its owner can rename or share it")
            }
            .returns::<GroceryListResponse>(operation, 200)
        }),
        Endpoint::new(Method::DELETE, ONE, WRITE, delete, |operation| {
            Description {
                ids: &[LIST],
                errors: &[(404, "The user has no such list.")],
                ..Description::new(
                    "Deletes a list and everything on it. Only its owner can do this",
                )
            }
            .returns_nothing(operation)
        }),
    ]
}

fn categories(module: &Arc<GroceryModule>) -> Vec<GroceryEndpoint> {
    const ALL: &str = "/lists/{id}/categories";
    const ONE: &str = "/lists/{id}/categories/{categoryId}";
    const ORDER: &str = "/lists/{id}/categories/order";
    const IDS: [(&str, &str); 2] = [LIST, ("categoryId", "The ID of the category.")];
    const EXISTS: (u16, &str) = (
        409,
        "The list has too many categories, or another one with this name.",
    );
    const NO_CATEGORY: (u16, &str) = (
        404,
        "The user sees no such list, or it has no such category.",
    );
    let read = with!(module, async |caller in Caller, Ids([id]) in Ids<1>, Paged(page) in Paged| {
        let categories = module.categories(&caller.user, id, page).await;
        Ok(Json(page_of::<_, GroceryCategoryResponse>(categories.map_err(failed)?)).into_response())
    });
    let add = with!(module, async |
        caller in Caller, Ids([id]) in Ids<1>, Content(values) in Content<GroceryCategoryRequest>
    | {
        let category = module.add_category(&caller.user, id, values.into()).await;
        Ok((StatusCode::CREATED, Json(GroceryCategoryResponse::from(category.map_err(failed)?))).into_response())
    });
    let order = with!(module, async |
        caller in Caller, Ids([id]) in Ids<1>, Content(order) in Content<GroceryCategoryOrderRequest>
    | {
        let categories = module.order_categories(&caller.user, id, order.ids).await;
        Ok(Json(page_of::<_, GroceryCategoryResponse>(categories.map_err(failed)?)).into_response())
    });
    let change = with!(module, async |
        caller in Caller, Ids([list, id]) in Ids<2>, Content(values) in Content<GroceryCategoryRequest>
    | {
        let category = module.change_category(&caller.user, list, id, values.into()).await;
        Ok(Json(GroceryCategoryResponse::from(category.map_err(failed)?)).into_response())
    });
    let delete = with!(module, async |caller in Caller, Ids([list, id]) in Ids<2>| {
        let deleted = module.delete_category(&caller.user, list, id).await;
        deleted.map_err(failed)?;
        Ok(StatusCode::NO_CONTENT.into_response())
    });
    vec![
        Endpoint::new(Method::GET, ALL, READ, read, |operation| {
            Description {
                ids: &[LIST],
                query: &PAGE,
                errors: &[NO_PAGE, NO_LIST],
                ..Description::new("The categories of a list, in their order")
            }
            .returns::<PageResponse<GroceryCategoryResponse>>(operation, 200)
        }),
        Endpoint::new(Method::POST, ALL, WRITE, add, |operation| {
            const INVALID: (u16, &str) =
                (400, "The name or the icon is not valid, or the request is.");
            Description {
                ids: &[LIST],
                errors: &[INVALID, NO_LIST, EXISTS, NO_ROOM],
                ..Description::new("Adds a category at the end of a list")
            }
            .returns::<GroceryCategoryResponse>(operation, 201)
        }),
        Endpoint::new(Method::PUT, ORDER, WRITE, order, |operation| {
            Description {
                ids: &[LIST],
                errors: &[
                    (
                        400,
                        "These are not all categories of the list, each of them once.",
                    ),
                    NO_LIST,
                ],
                ..Description::new("Changes the order of the categories of a list")
            }
            .returns::<PageResponse<GroceryCategoryResponse>>(operation, 200)
        }),
        Endpoint::new(Method::PUT, ONE, WRITE, change, |operation| {
            Description {
                ids: &IDS,
                errors: &[
                    (400, "The name or the icon is not valid, or the request is."),
                    NO_CATEGORY,
                    EXISTS,
                ],
                ..Description::new("Changes a category of a list")
            }
            .returns::<GroceryCategoryResponse>(operation, 200)
        }),
        Endpoint::new(Method::DELETE, ONE, WRITE, delete, |operation| {
            Description {
                ids: &IDS,
                errors: &[NO_CATEGORY],
                ..Description::new(
                    "Deletes a category of a list. Its items stay without a category",
                )
            }
            .returns_nothing(operation)
        }),
    ]
}

fn items(module: &Arc<GroceryModule>) -> Vec<GroceryEndpoint> {
    const OF_LIST: &str = "/lists/{id}/items";
    const SUGGESTIONS: &str = "/lists/{id}/suggestions";
    const SUGGESTION: &str = "/lists/{id}/suggestions/{suggestionId}";
    const ALL: &str = "/items";
    const ONE: &str = "/items/{id}";
    const CATEGORY: &str = "/items/{id}/category";
    const CHECK: &str = "/items/{id}/check";
    const INVALID: (u16, &str) = (
        400,
        "The name, the amount or the unit is not valid, or the request is.",
    );
    let read_all = with!(module, async |
        caller in Caller, Ids([id]) in Ids<1>, Paged(page) in Paged, QueryOf(shown) in QueryOf<ItemsQueryRequest>
    | {
        let checked = shown.checked.is_some_and(|checked| checked == "true");
        let items = module.items(&caller.user, id, checked, page).await;
        Ok(Json(page_of::<_, GroceryItemResponse>(items.map_err(failed)?)).into_response())
    });
    let suggest = with!(module, async |
        caller in Caller, Ids([id]) in Ids<1>, Paged(page) in Paged, QueryOf(search) in QueryOf<SuggestionsQueryRequest>
    | {
        let text = search.text.unwrap_or_default();
        let suggestions = module.suggestions(&caller.user, id, &text, page).await;
        Ok(Json(page_of::<_, GrocerySuggestionResponse>(suggestions.map_err(failed)?)).into_response())
    });
    let forget = with!(module, async |caller in Caller, Ids([list, id]) in Ids<2>| {
        module.forget(&caller.user, list, id).await.map_err(failed)?;
        Ok(StatusCode::NO_CONTENT.into_response())
    });
    let add = with!(module, async |caller in Caller, Content(item) in Content<GroceryNewItemRequest>| {
        let item = module.add_item(&caller.user, item.into()).await;
        Ok((StatusCode::CREATED, Json(GroceryItemResponse::from(item.map_err(failed)?))).into_response())
    });
    let read = with!(module, async |caller in Caller, Ids([id]) in Ids<1>| {
        let item = module.item(&caller.user, id).await;
        Ok(Json(GroceryItemResponse::from(item.map_err(failed)?)).into_response())
    });
    let change = with!(module, async |
        caller in Caller, Ids([id]) in Ids<1>, Content(values) in Content<GroceryItemRequest>
    | {
        let item = module.change_item(&caller.user, id, values.into()).await;
        Ok(Json(GroceryItemResponse::from(item.map_err(failed)?)).into_response())
    });
    let set_category = with!(module, async |
        caller in Caller, Ids([id]) in Ids<1>, Content(category) in Content<GroceryItemCategoryRequest>
    | {
        let item = module.set_category(&caller.user, id, category.category_id).await;
        Ok(Json(GroceryItemResponse::from(item.map_err(failed)?)).into_response())
    });
    let check = with!(module, async |caller in Caller, Ids([id]) in Ids<1>| {
        let item = module.check_item(&caller.user, id).await;
        Ok(Json(GroceryItemResponse::from(item.map_err(failed)?)).into_response())
    });
    let delete = with!(module, async |caller in Caller, Ids([id]) in Ids<1>| {
        module.delete_item(&caller.user, id).await.map_err(failed)?;
        Ok(StatusCode::NO_CONTENT.into_response())
    });
    vec![
        Endpoint::new(Method::GET, OF_LIST, READ, read_all, |operation| {
            const CHECKED: (&str, &str, &str) = (
                "checked",
                "boolean",
                "Whether the latest bought item of each name that is not to buy is included.",
            );
            Description {
                ids: &[LIST],
                query: &[CHECKED, PAGE[0], PAGE[1]],
                errors: &[NO_PAGE, NO_LIST],
                ..Description::new("The items to buy, by the order of their categories")
            }
            .returns::<PageResponse<GroceryItemResponse>>(operation, 200)
        }),
        Endpoint::new(Method::GET, SUGGESTIONS, READ, suggest, |operation| {
            const TEXT: (&str, &str, &str) = ("text", "string", "What the names contain.");
            let summary =
                "The names of earlier items that are not to buy, the most used ones first";
            Description {
                ids: &[LIST],
                query: &[TEXT, PAGE[0], PAGE[1]],
                errors: &[NO_PAGE, NO_LIST],
                ..Description::new(summary)
            }
            .returns::<PageResponse<GrocerySuggestionResponse>>(operation, 200)
        }),
        Endpoint::new(Method::DELETE, SUGGESTION, WRITE, forget, |operation| {
            Description {
                ids: &[LIST, ("suggestionId", "The ID of the suggestion.")],
                errors: &[(
                    404,
                    "The user sees no such list, or it has no such suggestion.",
                )],
                ..Description::new("Removes a suggestion, and all bought items with its name")
            }
            .returns_nothing(operation)
        }),
        Endpoint::new(Method::POST, ALL, WRITE, add, |operation| {
            Description {
                errors: &[
                    INVALID,
                    (409, "There are too many items to buy."),
                    (
                        422,
                        "The user sees no such list, or the category does not belong to it.",
                    ),
                    NO_ROOM,
                ],
                ..Description::new("Adds an item to a list")
            }
            .returns::<GroceryItemResponse>(operation, 201)
        }),
        Endpoint::new(Method::GET, ONE, READ, read, |operation| {
            Description {
                ids: &[ITEM],
                errors: &[NO_ITEM],
                ..Description::new("An item, also one that was bought")
            }
            .returns::<GroceryItemResponse>(operation, 200)
        }),
        Endpoint::new(Method::PUT, ONE, WRITE, change, |operation| {
            Description {
                ids: &[ITEM],
                errors: &[INVALID, NO_ITEM, UNKNOWN_CATEGORY],
                ..Description::new("Changes an item. What is missing is removed")
            }
            .returns::<GroceryItemResponse>(operation, 200)
        }),
        Endpoint::new(Method::PUT, CATEGORY, WRITE, set_category, |operation| {
            Description {
                ids: &[ITEM],
                errors: &[
                    (400, "The request is not valid."),
                    NO_ITEM,
                    UNKNOWN_CATEGORY,
                ],
                ..Description::new("Changes the category of an item")
            }
            .returns::<GroceryItemResponse>(operation, 200)
        }),
        Endpoint::new(Method::POST, CHECK, WRITE, check, |operation| {
            Description {
                ids: &[ITEM],
                errors: &[(404, "The user sees no such item that is to buy.")],
                ..Description::new("The item was bought")
            }
            .returns::<GroceryItemResponse>(operation, 200)
        }),
        Endpoint::new(Method::DELETE, ONE, WRITE, delete, |operation| {
            Description {
                ids: &[ITEM],
                errors: &[NO_ITEM],
                ..Description::new("Deletes an item, also from the history of the list")
            }
            .returns_nothing(operation)
        }),
    ]
}

#[cfg(test)]
mod tests {
    use blcks_module_grocery::{Item, List, Time};
    use serde_json::json;

    use super::*;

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
