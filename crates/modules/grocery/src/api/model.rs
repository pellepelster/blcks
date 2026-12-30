//! The API types of the grocery lists (API-13).

use blcks_base::{Page, Pagination};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize, Serializer, ser};
use time::OffsetDateTime;
use time::macros::format_description;

use crate::{
    Category, CategoryValues, DiscoveredItem, GroceryModule, Item, ItemValues, List, ListValues,
    NewItem, Photo, Suggestion, Time,
};

/// Milliseconds since 1970, sent as text, e.g. `2026-10-29T08:00:00.000Z`.
#[derive(JsonSchema)]
#[schemars(inline, transparent)]
pub(super) struct TimeResponse(#[schemars(with = "String")] i64);

impl From<Time> for TimeResponse {
    fn from(time: Time) -> Self {
        Self(time.0)
    }
}

impl Serialize for TimeResponse {
    fn serialize<S: Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
        // Always has the same length, so that all clients understand it.
        let format = format_description!(
            "[year]-[month]-[day]T[hour]:[minute]:[second].[subsecond digits:3]Z"
        );
        let nanoseconds = i128::from(self.0) * 1_000_000;
        let time = OffsetDateTime::from_unix_timestamp_nanos(nanoseconds);
        let time = time.map_err(ser::Error::custom)?.format(format);
        serializer.serialize_str(&time.map_err(ser::Error::custom)?)
    }
}

/// Which part of a list is requested, as it is in the path.
#[derive(Deserialize)]
pub(super) struct PageQueryRequest {
    pub(super) offset: Option<String>,
    pub(super) limit: Option<String>,
}

/// Only true if it is written like this, everything else means false.
#[derive(Deserialize)]
pub(super) struct ItemsQueryRequest {
    pub(super) checked: Option<String>,
}

#[derive(Deserialize)]
pub(super) struct SuggestionsQueryRequest {
    pub(super) text: Option<String>,
}

#[derive(Deserialize)]
pub(super) struct PhotoQueryRequest {
    pub(super) size: Option<String>,
}

#[derive(Serialize, JsonSchema)]
#[schemars(rename = "PageOf{T}")]
pub(super) struct PageResponse<T> {
    items: Vec<T>,
    pagination: PaginationResponse,
}

impl<T, R: From<T>> From<Page<T>> for PageResponse<R> {
    fn from(page: Page<T>) -> Self {
        Self {
            items: page.items.into_iter().map(R::from).collect(),
            pagination: page.pagination.into(),
        }
    }
}

#[derive(Serialize, JsonSchema)]
pub(super) struct PaginationResponse {
    offset: i64,
    limit: u32,
    /// Of all pages together.
    total: i64,
}

impl From<Pagination> for PaginationResponse {
    fn from(pagination: Pagination) -> Self {
        Self {
            offset: pagination.offset,
            limit: pagination.limit,
            total: pagination.total,
        }
    }
}

#[derive(Deserialize, JsonSchema)]
#[serde(deny_unknown_fields)]
pub(super) struct GroceryListRequest {
    name: String,
    /// Whether everybody who can log in sees and changes the list.
    #[serde(default)]
    shared: bool,
    /// One emoji, missing or empty for none.
    #[serde(default)]
    icon: Option<String>,
}

impl From<GroceryListRequest> for ListValues {
    fn from(list: GroceryListRequest) -> Self {
        Self {
            name: list.name,
            shared: list.shared,
            icon: list.icon,
        }
    }
}

/// As one user sees it.
#[derive(Serialize, JsonSchema)]
#[serde(rename_all = "camelCase")]
pub(super) struct GroceryListResponse {
    id: i64,
    name: String,
    /// Whether everybody who can log in sees and changes the list.
    shared: bool,
    /// Whether it belongs to the user, who then can rename, share and delete it.
    mine: bool,
    /// Whether the owner was deleted, so that an administrator can make another user the owner. Missing if not.
    #[serde(skip_serializing_if = "std::ops::Not::not")]
    owner_deleted: bool,
    /// How many items are to buy.
    items: i64,
    /// One emoji, null for none.
    icon: Option<String>,
    created_at: TimeResponse,
    /// Null until it is changed.
    updated_at: Option<TimeResponse>,
}

impl From<List> for GroceryListResponse {
    fn from(list: List) -> Self {
        Self {
            id: list.id,
            name: list.name,
            shared: list.shared,
            mine: list.mine,
            owner_deleted: list.owner_deleted,
            items: list.items,
            icon: list.icon,
            created_at: list.created_at.into(),
            updated_at: list.updated_at.map(TimeResponse::from),
        }
    }
}

/// Who gets the list of a deleted user (LIST-4).
#[derive(Deserialize, JsonSchema)]
#[serde(deny_unknown_fields)]
pub(super) struct GroceryOwnerRequest {
    /// The email address of a user.
    pub(super) owner: String,
}

#[derive(Deserialize, JsonSchema)]
#[serde(deny_unknown_fields)]
pub(super) struct GroceryCategoryRequest {
    name: String,
    /// One emoji, missing or empty for none.
    #[serde(default)]
    icon: Option<String>,
}

impl From<GroceryCategoryRequest> for CategoryValues {
    fn from(category: GroceryCategoryRequest) -> Self {
        Self {
            name: category.name,
            icon: category.icon,
        }
    }
}

#[derive(Serialize, JsonSchema)]
pub(super) struct GroceryCategoryResponse {
    id: i64,
    name: String,
    /// One emoji, null for none.
    icon: Option<String>,
}

impl From<Category> for GroceryCategoryResponse {
    fn from(category: Category) -> Self {
        Self {
            id: category.id,
            name: category.name,
            icon: category.icon,
        }
    }
}

#[derive(Deserialize, JsonSchema)]
#[serde(deny_unknown_fields)]
pub(super) struct GroceryCategoryOrderRequest {
    /// All categories of the list, each of them once.
    pub(super) ids: Vec<i64>,
}

#[derive(Deserialize, JsonSchema)]
#[serde(deny_unknown_fields, rename_all = "camelCase")]
pub(super) struct GroceryItemRequest {
    name: String,
    /// Positive, with at most 3 decimal places.
    #[serde(default)]
    amount: Option<f64>,
    /// Any text, only with an amount.
    #[serde(default)]
    unit: Option<String>,
    /// One of the categories of the list, missing for none.
    #[serde(default)]
    category_id: Option<i64>,
}

impl From<GroceryItemRequest> for ItemValues {
    fn from(item: GroceryItemRequest) -> Self {
        Self {
            name: item.name,
            amount: item.amount,
            unit: item.unit,
            category_id: item.category_id,
        }
    }
}

/// An item always names its list (LIST-1).
#[derive(Deserialize, JsonSchema)]
#[serde(deny_unknown_fields, rename_all = "camelCase")]
pub(super) struct GroceryNewItemRequest {
    list_id: i64,
    name: String,
    /// Positive, with at most 3 decimal places.
    #[serde(default)]
    amount: Option<f64>,
    /// Any text, only with an amount.
    #[serde(default)]
    unit: Option<String>,
    /// One of the categories of the list. If it is missing, the item gets the one of the latest item with
    /// the same name on the list.
    #[serde(default)]
    category_id: Option<i64>,
}

impl From<GroceryNewItemRequest> for NewItem {
    fn from(item: GroceryNewItemRequest) -> Self {
        Self {
            list_id: item.list_id,
            name: item.name,
            amount: item.amount,
            unit: item.unit,
            category_id: item.category_id,
        }
    }
}

#[derive(Deserialize, JsonSchema)]
#[serde(deny_unknown_fields, rename_all = "camelCase")]
pub(super) struct GroceryItemCategoryRequest {
    /// One of the categories of the list, null or missing for none.
    #[serde(default)]
    pub(super) category_id: Option<i64>,
}

#[derive(Serialize, JsonSchema)]
#[serde(rename_all = "camelCase")]
pub(super) struct GroceryItemResponse {
    id: i64,
    list_id: i64,
    name: String,
    amount: Option<f64>,
    unit: Option<String>,
    /// A category of its list, null for none.
    category_id: Option<i64>,
    created_at: TimeResponse,
    /// Null until it is changed.
    updated_at: Option<TimeResponse>,
    /// When it was bought, missing while it is to buy.
    #[serde(skip_serializing_if = "Option::is_none")]
    checked_at: Option<TimeResponse>,
    /// Missing if it has none (GROCERY-4).
    #[serde(skip_serializing_if = "Option::is_none")]
    photo_id: Option<i64>,
}

impl From<Item> for GroceryItemResponse {
    fn from(item: Item) -> Self {
        Self {
            id: item.id,
            list_id: item.list_id,
            name: item.name,
            amount: item.amount,
            unit: item.unit,
            category_id: item.category_id,
            created_at: item.created_at.into(),
            updated_at: item.updated_at.map(TimeResponse::from),
            checked_at: item.checked_at.map(TimeResponse::from),
            photo_id: item.photo_id,
        }
    }
}

/// A name that was on the list before, with the values of the latest item (GROCERY-3).
#[derive(Serialize, JsonSchema)]
#[serde(rename_all = "camelCase")]
pub(super) struct GrocerySuggestionResponse {
    /// The ID of the latest item.
    id: i64,
    name: String,
    amount: Option<f64>,
    unit: Option<String>,
    /// A category of the list, null for none.
    category_id: Option<i64>,
    /// Missing if the item has none.
    #[serde(skip_serializing_if = "Option::is_none")]
    photo_id: Option<i64>,
}

impl From<Suggestion> for GrocerySuggestionResponse {
    fn from(suggestion: Suggestion) -> Self {
        Self {
            id: suggestion.id,
            name: suggestion.name,
            amount: suggestion.amount,
            unit: suggestion.unit,
            category_id: suggestion.category_id,
            photo_id: suggestion.photo_id,
        }
    }
}

#[derive(Serialize, JsonSchema)]
#[serde(rename_all = "camelCase")]
pub(super) struct FileResponse {
    id: i64,
    content_type: String,
    /// In bytes.
    size: i64,
    /// Where who uploaded it gets the photo.
    url: String,
    /// Where who uploaded it gets a small copy.
    thumbnail_url: String,
    created_at: TimeResponse,
}

impl From<Photo> for FileResponse {
    fn from(photo: Photo) -> Self {
        // MODULE-5
        let url = format!("/v1/{}/files/{}", GroceryModule::TYPE, photo.id);
        Self {
            id: photo.id,
            content_type: photo.content_type,
            size: photo.size,
            thumbnail_url: format!("{url}/thumbnail"),
            url,
            created_at: photo.created_at.into(),
        }
    }
}

#[derive(Deserialize, JsonSchema)]
#[serde(deny_unknown_fields, rename_all = "camelCase")]
pub(super) struct GroceryPhotoRequest {
    /// A photo that the user uploaded.
    pub(super) file_id: i64,
}

#[derive(Serialize, JsonSchema)]
#[serde(rename_all = "camelCase")]
pub(super) struct GrocerySettingsResponse {
    /// Whether the user can find the items in a photo now. Each user turns this on in their own settings.
    pub(super) discover_items: bool,
    /// Whether an administrator has set up the AI.
    pub(super) ai_configured: bool,
}

#[derive(Serialize, JsonSchema)]
pub(super) struct GroceryDiscoveredResponse {
    items: Vec<GroceryDiscoveredItemResponse>,
}

impl From<Vec<DiscoveredItem>> for GroceryDiscoveredResponse {
    fn from(items: Vec<DiscoveredItem>) -> Self {
        Self {
            items: items.into_iter().map(Into::into).collect(),
        }
    }
}

/// An item that the AI found. It is on no list.
#[derive(Serialize, JsonSchema)]
pub(super) struct GroceryDiscoveredItemResponse {
    name: String,
    /// Missing if it has none.
    #[serde(skip_serializing_if = "Option::is_none")]
    amount: Option<f64>,
    /// Missing if it has none.
    #[serde(skip_serializing_if = "Option::is_none")]
    unit: Option<String>,
}

impl From<DiscoveredItem> for GroceryDiscoveredItemResponse {
    fn from(item: DiscoveredItem) -> Self {
        Self {
            name: item.name,
            amount: item.amount,
            unit: item.unit,
        }
    }
}
