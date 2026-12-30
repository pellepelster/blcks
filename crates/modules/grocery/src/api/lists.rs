//! Endpoints for the lists themselves.

use super::model::{GroceryListRequest, GroceryListResponse, GroceryOwnerRequest};
use super::*;
use crate::constants::{
    INVALID_NAME_OR_ICON, LIST_ID, LIST_OWNER_PATH, LIST_PATH, LISTS_PATH, NO_LIST, NO_PAGE,
    NO_ROOM, READ, WRITE,
};

pub(crate) fn endpoints(module: &Arc<GroceryModule>) -> Vec<Endpoint> {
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
            LIST_OWNER_PATH,
            Permission::ListsAssign,
            set_owner,
            |operation| {
                Description {
                ids: &[LIST_ID],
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
        Endpoint::new(Method::GET, LISTS_PATH, READ, read_all, |operation| {
            let summary =
                "The lists of the user, and those that others share. Who never had one gets one";
            Description {
                query: &PAGE_QUERY,
                errors: &[NO_PAGE],
                ..Description::new(summary)
            }
            .returns::<PageResponse<GroceryListResponse>>(operation, 200)
        }),
        Endpoint::new(Method::POST, LISTS_PATH, WRITE, add, |operation| {
            Description {
                errors: &[
                    INVALID_NAME_OR_ICON,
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
        Endpoint::new(Method::GET, LIST_PATH, READ, read, |operation| {
            Description {
                ids: &[LIST_ID],
                errors: &[NO_LIST],
                ..Description::new("A list")
            }
            .returns::<GroceryListResponse>(operation, 200)
        }),
        Endpoint::new(Method::PUT, LIST_PATH, WRITE, change, |operation| {
            Description {
                ids: &[LIST_ID],
                errors: &[
                    INVALID_NAME_OR_ICON,
                    (403, "Only the owner can rename or share the list."),
                    NO_LIST,
                    (409, "The owner has another list with this name."),
                ],
                ..Description::new("Changes a list. Only its owner can rename or share it")
            }
            .returns::<GroceryListResponse>(operation, 200)
        }),
        Endpoint::new(Method::DELETE, LIST_PATH, WRITE, delete, |operation| {
            Description {
                ids: &[LIST_ID],
                errors: &[(404, "The user has no such list.")],
                ..Description::new(
                    "Deletes a list and everything on it. Only its owner can do this",
                )
            }
            .returns_nothing(operation)
        }),
    ]
}
