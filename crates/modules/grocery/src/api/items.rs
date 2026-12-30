//! Endpoints for the items of the lists, and for the suggestions.

use super::model::{
    GroceryItemCategoryRequest, GroceryItemRequest, GroceryItemResponse, GroceryNewItemRequest,
    GrocerySuggestionResponse, ItemsQueryRequest, SuggestionsQueryRequest,
};
use super::*;
use crate::constants::{
    CHECKED_QUERY, INVALID_ITEM, ITEM_CATEGORY_PATH, ITEM_CHECK_PATH, ITEM_ID, ITEM_PATH,
    ITEMS_OF_LIST_PATH, ITEMS_PATH, LIST_ID, NO_ITEM, NO_LIST, NO_PAGE, NO_ROOM, READ,
    SUGGESTION_PATH, SUGGESTIONS_PATH, TEXT_QUERY, UNKNOWN_CATEGORY, WRITE,
};

pub(crate) fn endpoints(module: &Arc<GroceryModule>) -> Vec<Endpoint> {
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
        Endpoint::new(
            Method::GET,
            ITEMS_OF_LIST_PATH,
            READ,
            read_all,
            |operation| {
                Description {
                    ids: &[LIST_ID],
                    query: &[CHECKED_QUERY, PAGE_QUERY[0], PAGE_QUERY[1]],
                    errors: &[NO_PAGE, NO_LIST],
                    ..Description::new("The items to buy, by the order of their categories")
                }
                .returns::<PageResponse<GroceryItemResponse>>(operation, 200)
            },
        ),
        Endpoint::new(Method::GET, SUGGESTIONS_PATH, READ, suggest, |operation| {
            let summary =
                "The names of earlier items that are not to buy, the most used ones first";
            Description {
                ids: &[LIST_ID],
                query: &[TEXT_QUERY, PAGE_QUERY[0], PAGE_QUERY[1]],
                errors: &[NO_PAGE, NO_LIST],
                ..Description::new(summary)
            }
            .returns::<PageResponse<GrocerySuggestionResponse>>(operation, 200)
        }),
        Endpoint::new(
            Method::DELETE,
            SUGGESTION_PATH,
            WRITE,
            forget,
            |operation| {
                Description {
                    ids: &[LIST_ID, ("suggestionId", "The ID of the suggestion.")],
                    errors: &[(
                        404,
                        "The user sees no such list, or it has no such suggestion.",
                    )],
                    ..Description::new("Removes a suggestion, and all bought items with its name")
                }
                .returns_nothing(operation)
            },
        ),
        Endpoint::new(Method::POST, ITEMS_PATH, WRITE, add, |operation| {
            Description {
                errors: &[
                    INVALID_ITEM,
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
        Endpoint::new(Method::GET, ITEM_PATH, READ, read, |operation| {
            Description {
                ids: &[ITEM_ID],
                errors: &[NO_ITEM],
                ..Description::new("An item, also one that was bought")
            }
            .returns::<GroceryItemResponse>(operation, 200)
        }),
        Endpoint::new(Method::PUT, ITEM_PATH, WRITE, change, |operation| {
            Description {
                ids: &[ITEM_ID],
                errors: &[INVALID_ITEM, NO_ITEM, UNKNOWN_CATEGORY],
                ..Description::new("Changes an item. What is missing is removed")
            }
            .returns::<GroceryItemResponse>(operation, 200)
        }),
        Endpoint::new(
            Method::PUT,
            ITEM_CATEGORY_PATH,
            WRITE,
            set_category,
            |operation| {
                Description {
                    ids: &[ITEM_ID],
                    errors: &[
                        (400, "The request is not valid."),
                        NO_ITEM,
                        UNKNOWN_CATEGORY,
                    ],
                    ..Description::new("Changes the category of an item")
                }
                .returns::<GroceryItemResponse>(operation, 200)
            },
        ),
        Endpoint::new(Method::POST, ITEM_CHECK_PATH, WRITE, check, |operation| {
            Description {
                ids: &[ITEM_ID],
                errors: &[(404, "The user sees no such item that is to buy.")],
                ..Description::new("The item was bought")
            }
            .returns::<GroceryItemResponse>(operation, 200)
        }),
        Endpoint::new(Method::DELETE, ITEM_PATH, WRITE, delete, |operation| {
            Description {
                ids: &[ITEM_ID],
                errors: &[NO_ITEM],
                ..Description::new("Deletes an item, also from the history of the list")
            }
            .returns_nothing(operation)
        }),
    ]
}
