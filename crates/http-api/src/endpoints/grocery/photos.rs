//! Endpoints for the photos of the items (GROCERY-4). A photo is uploaded first, and then given to an item.

use std::io;

use aide::openapi::{MediaType, RequestBody, Response as DescribedResponse};
use axum::body::Body;
use axum::http::HeaderValue;
use blcks_module_grocery::{
    DiscoveredItem, MAX_PHOTO_SIZE, Photo, PhotoContent, THUMBNAIL_SIZE, Time,
};
use futures_util::{TryStreamExt, stream};
use tokio::io::AsyncReadExt;
use tokio_util::io::StreamReader;

use super::*;

/// The ID names the content, a new photo has another one.
const NEVER_CHANGES: &str = "private, max-age=31536000, immutable";

#[derive(Serialize, JsonSchema)]
#[serde(rename_all = "camelCase")]
#[schemars(rename = "FileResponse")]
struct UploadedPhoto {
    id: i64,
    content_type: String,
    /// In bytes.
    size: i64,
    /// Where who uploaded it gets the photo.
    url: String,
    /// Where who uploaded it gets a small copy.
    thumbnail_url: String,
    created_at: Time,
}

impl UploadedPhoto {
    fn new(photo: Photo) -> Self {
        // MODULE-5
        let url = format!("/v1/{}/files/{}", GroceryModule::TYPE, photo.id);
        Self {
            id: photo.id,
            content_type: photo.content_type,
            size: photo.size,
            thumbnail_url: format!("{url}/thumbnail"),
            url,
            created_at: photo.created_at,
        }
    }
}

#[derive(Deserialize, JsonSchema)]
#[schemars(rename = "GroceryPhotoRequest")]
#[serde(deny_unknown_fields, rename_all = "camelCase")]
struct PhotoOfItem {
    /// A photo that the user uploaded.
    file_id: i64,
}

#[derive(Serialize, JsonSchema)]
#[serde(rename_all = "camelCase")]
#[schemars(rename = "GrocerySettingsResponse")]
struct Features {
    /// Whether the user can find the items in a photo now. Each user turns this on in their own settings.
    discover_items: bool,
    /// Whether an administrator has set up the AI.
    ai_configured: bool,
}

#[derive(Serialize, JsonSchema)]
#[schemars(rename = "GroceryDiscoveredResponse")]
struct DiscoveredItems {
    items: Vec<DiscoveredItem>,
}

#[derive(Deserialize)]
struct RawSize {
    size: Option<String>,
}

fn sent(photo: PhotoContent) -> Response {
    let content = stream::try_unfold(photo.content, async |mut content| {
        let mut part = Vec::with_capacity(64 * 1024);
        let read = content.read_buf(&mut part).await?;
        Ok::<_, io::Error>((read > 0).then_some((part, content)))
    });
    let mut response = Body::from_stream(content).into_response();
    let headers = response.headers_mut();
    if let Ok(content_type) = HeaderValue::from_str(&photo.content_type) {
        headers.insert(header::CONTENT_TYPE, content_type);
    }
    headers.insert(header::CONTENT_LENGTH, photo.size.into());
    let never_changes = HeaderValue::from_static(NEVER_CHANGES);
    headers.insert(header::CACHE_CONTROL, never_changes);
    response
}

pub(super) fn endpoints(module: &Arc<GroceryModule>) -> Vec<GroceryEndpoint> {
    const UPLOAD: &str = "/files";
    const UPLOADED: &str = "/files/{id}";
    const THUMBNAIL: &str = "/files/{id}/thumbnail";
    const DISCOVER: &str = "/files/{id}/discover/items";
    const FEATURES: &str = "/features";
    const OF_ITEM: &str = "/items/{id}/photo";
    const CONTENT: &str = "/items/{id}/photo/{fileId}";
    const PHOTO: (&str, &str) = ("id", "The ID of the photo.");
    const NO_PHOTO: (u16, &str) = (
        404,
        "The user uploaded no such photo, or it can not be read.",
    );
    const BUSY: (u16, &str) = (
        503,
        "Too many small copies are made right now, or the token can not be checked. Try again after the \
         seconds of `Retry-After`.",
    );
    let upload = with!(module, async |caller in Caller, body in Body| {
        let content = StreamReader::new(body.into_data_stream().map_err(io::Error::other));
        let photo = module.add_photo(&caller.user, content).await.map_err(caller.failed())?;
        Ok((StatusCode::CREATED, Json(UploadedPhoto::new(photo))).into_response())
    });
    let read = with!(module, async |caller in Caller, Ids([id]) in Ids<1>| {
        let photo = module.own_photo(&caller.user, id, None).await;
        Ok(sent(photo.map_err(caller.failed())?))
    });
    let read_thumbnail = with!(module, async |caller in Caller, Ids([id]) in Ids<1>| {
        let photo = module.own_photo(&caller.user, id, Some(THUMBNAIL_SIZE)).await;
        Ok(sent(photo.map_err(caller.failed())?))
    });
    let set = with!(module, async |
        caller in Caller, Ids([id]) in Ids<1>, Content(photo) in Content<PhotoOfItem>
    | {
        let item = module.set_photo(&caller.user, id, Some(photo.file_id)).await;
        Ok(Json(item.map_err(caller.failed())?).into_response())
    });
    let remove = with!(module, async |caller in Caller, Ids([id]) in Ids<1>| {
        module.set_photo(&caller.user, id, None).await.map_err(caller.failed())?;
        Ok(StatusCode::NO_CONTENT.into_response())
    });
    let read_of_item = with!(module, async |
        caller in Caller, Ids([item, id]) in Ids<2>, QueryOf(size) in QueryOf<RawSize>
    | {
        let size = size.size.map(|size| size.parse().ok().filter(|size| *size > 0));
        if size == Some(None) {
            let errors = [&texts::MALFORMED_REQUEST];
            return Err(Failure::new(StatusCode::BAD_REQUEST, &errors, caller.language));
        }
        let photo = module.item_photo(&caller.user, item, id, size.flatten()).await;
        Ok(sent(photo.map_err(caller.failed())?))
    });
    let read_features = with!(module, async |caller in Caller| {
        let ai_configured = module.has_ai().await;
        let wants_ai = module.wants_ai(caller.account.as_deref()).await.map_err(caller.failed())?;
        let features = Features { discover_items: ai_configured && wants_ai, ai_configured };
        Ok(Json(features).into_response())
    });
    let discover = with!(module, async |caller in Caller, Ids([id]) in Ids<1>| {
        let items = module.discover(&caller.user, caller.account.as_deref(), id).await;
        let items = items.map_err(caller.failed())?;
        Ok(Json(DiscoveredItems { items }).into_response())
    });
    vec![
        Endpoint::new(Method::GET, FEATURES, READ, read_features, |operation| {
            let summary = "Which functions can be used now, because they need something else";
            Description::new(summary).returns::<Features>(operation, 200)
        }),
        Endpoint::new(Method::POST, DISCOVER, WRITE, discover, |operation| {
            let summary = "Finds the items in a photo of a recipe or a shopping list. The photo is sent to \
                           OpenRouter. Nothing is added to a list";
            Description {
                ids: &[PHOTO],
                errors: &[
                    NO_PHOTO,
                    (409, "The user has not turned on the AI, or OpenRouter is turned off or has no API key."),
                    (429, "The user sent too many photos in the last hour."),
                    (502, "OpenRouter did not answer, or not in a useful way."),
                ],
                ..Description::new(summary)
            }
            .returns::<DiscoveredItems>(operation, 200)
        }),
        Endpoint::new(Method::POST, UPLOAD, WRITE, upload, |operation| {
            let summary = "Stores a photo, so that an item can get it. It is deleted after a day if none does";
            let description = Description {
                errors: &[
                    (
                        400,
                        "This is no JPEG, PNG, GIF or WebP image, or it is too large on the screen.",
                    ),
                    (507, "The node has no room for more photos."),
                ],
                ..Description::new(summary)
            };
            let mut operation = description.returns::<UploadedPhoto>(operation, 201);
            let too_large = format!("The photo has more than {MAX_PHOTO_SIZE} bytes.");
            operation = failure(operation, 413, &too_large);
            let body = RequestBody {
                description: Some(
                    "The content of the photo. Its type is found by the content.".to_string(),
                ),
                content: any_image(),
                required: true,
                ..RequestBody::default()
            };
            operation.inner_mut().request_body = Some(ReferenceOr::Item(body));
            operation
        }),
        Endpoint::new(Method::GET, UPLOADED, READ, read, |operation| {
            let description = Description {
                ids: &[PHOTO],
                errors: &[NO_PHOTO],
                ..Description::new("A photo that the user uploaded")
            };
            returns_image(description.add_to(operation))
        }),
        Endpoint::new(Method::GET, THUMBNAIL, READ, read_thumbnail, |operation| {
            let description = Description {
                ids: &[PHOTO],
                errors: &[NO_PHOTO, BUSY],
                ..Description::new("A small copy of a photo that the user uploaded")
            };
            returns_image(description.add_to(operation))
        }),
        Endpoint::new(Method::PUT, OF_ITEM, WRITE, set, |operation| {
            Description {
                ids: &[ITEM],
                errors: &[
                    (400, "The request is not valid."),
                    NO_ITEM,
                    (422, "The user uploaded no such photo."),
                ],
                ..Description::new("Gives a photo to an item. It replaces another one")
            }
            .returns::<Item>(operation, 200)
        }),
        Endpoint::new(Method::DELETE, OF_ITEM, WRITE, remove, |operation| {
            Description {
                ids: &[ITEM],
                errors: &[NO_ITEM],
                ..Description::new("Removes the photo of an item")
            }
            .returns_nothing(operation)
        }),
        Endpoint::new(Method::GET, CONTENT, READ, read_of_item, |operation| {
            let description = Description {
                ids: &[ITEM, ("fileId", "The `photoId` of the item.")],
                query: &[(
                    "size",
                    "integer",
                    "How many pixels the longer side needs. The answer is the smallest copy that has them, or \
                     else the photo itself.",
                )],
                errors: &[
                    (400, "The size is not valid."),
                    (404, "The user sees no such item, or it has another photo."),
                    BUSY,
                ],
                ..Description::new("The photo of an item, for all who see the list")
            };
            returns_image(description.add_to(operation))
        }),
    ]
}

fn any_image<K: From<String> + std::hash::Hash + Eq, C: FromIterator<(K, MediaType)>>() -> C {
    [("image/*".to_string().into(), MediaType::default())]
        .into_iter()
        .collect()
}

fn returns_image(mut operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let response = DescribedResponse {
        description: SUCCESS.to_string(),
        content: any_image(),
        ..DescribedResponse::default()
    };
    let responses = operation.inner_mut().responses.get_or_insert_default();
    let status = DescribedStatus::Code(200);
    responses
        .responses
        .insert(status, ReferenceOr::Item(response));
    operation
}
