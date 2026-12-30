//! Endpoints for the categories of a list.

use super::model::{GroceryCategoryOrderRequest, GroceryCategoryRequest, GroceryCategoryResponse};
use super::*;
use crate::constants::{
    CATEGORIES_PATH, CATEGORY_EXISTS, CATEGORY_IDS, CATEGORY_ORDER_PATH, CATEGORY_PATH,
    INVALID_NAME_OR_ICON, LIST_ID, NO_CATEGORY, NO_LIST, NO_PAGE, NO_ROOM, READ, WRITE,
};

pub(crate) fn endpoints(module: &Arc<GroceryModule>) -> Vec<Endpoint> {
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
        Endpoint::new(Method::GET, CATEGORIES_PATH, READ, read, |operation| {
            Description {
                ids: &[LIST_ID],
                query: &PAGE_QUERY,
                errors: &[NO_PAGE, NO_LIST],
                ..Description::new("The categories of a list, in their order")
            }
            .returns::<PageResponse<GroceryCategoryResponse>>(operation, 200)
        }),
        Endpoint::new(Method::POST, CATEGORIES_PATH, WRITE, add, |operation| {
            Description {
                ids: &[LIST_ID],
                errors: &[INVALID_NAME_OR_ICON, NO_LIST, CATEGORY_EXISTS, NO_ROOM],
                ..Description::new("Adds a category at the end of a list")
            }
            .returns::<GroceryCategoryResponse>(operation, 201)
        }),
        Endpoint::new(
            Method::PUT,
            CATEGORY_ORDER_PATH,
            WRITE,
            order,
            |operation| {
                Description {
                    ids: &[LIST_ID],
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
            },
        ),
        Endpoint::new(Method::PUT, CATEGORY_PATH, WRITE, change, |operation| {
            Description {
                ids: &CATEGORY_IDS,
                errors: &[INVALID_NAME_OR_ICON, NO_CATEGORY, CATEGORY_EXISTS],
                ..Description::new("Changes a category of a list")
            }
            .returns::<GroceryCategoryResponse>(operation, 200)
        }),
        Endpoint::new(Method::DELETE, CATEGORY_PATH, WRITE, delete, |operation| {
            Description {
                ids: &CATEGORY_IDS,
                errors: &[NO_CATEGORY],
                ..Description::new(
                    "Deletes a category of a list. Its items stay without a category",
                )
            }
            .returns_nothing(operation)
        }),
    ]
}
