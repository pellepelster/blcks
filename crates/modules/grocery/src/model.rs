//! The types of the lists, what the AI answers, and the details of the health of the module (CODE-2).

use schemars::JsonSchema;
use serde::Serialize;

/// Milliseconds since 1970.
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord)]
pub(crate) struct Time(pub(crate) i64);

/// As one user sees it.
#[derive(Clone, Debug, PartialEq)]
pub(crate) struct List {
    pub(crate) id: i64,
    pub(crate) name: String,
    /// Whether everybody who can log in sees and changes the list.
    pub(crate) shared: bool,
    /// Whether it belongs to the user, who then can rename, share and delete it.
    pub(crate) mine: bool,
    /// Whether the owner was deleted, so that an administrator can make another user the owner.
    pub(crate) owner_deleted: bool,
    /// How many items are to buy.
    pub(crate) items: i64,
    /// One emoji, `None` if it has none.
    pub(crate) icon: Option<String>,
    pub(crate) created_at: Time,
    /// `None` until it is changed.
    pub(crate) updated_at: Option<Time>,
}

#[derive(Clone, Debug, PartialEq)]
pub(crate) struct Category {
    pub(crate) id: i64,
    pub(crate) name: String,
    /// One emoji, `None` if it has none.
    pub(crate) icon: Option<String>,
}

#[derive(Clone, Debug, PartialEq)]
pub(crate) struct Item {
    pub(crate) id: i64,
    pub(crate) list_id: i64,
    pub(crate) name: String,
    pub(crate) amount: Option<f64>,
    pub(crate) unit: Option<String>,
    /// A category of its list, `None` if it has none.
    pub(crate) category_id: Option<i64>,
    pub(crate) created_at: Time,
    /// `None` until it is changed.
    pub(crate) updated_at: Option<Time>,
    /// When it was bought, `None` while it is to buy.
    pub(crate) checked_at: Option<Time>,
    /// `None` if it has none (GROCERY-4).
    pub(crate) photo_id: Option<i64>,
}

/// A photo that a user uploaded.
#[derive(Clone, Debug, PartialEq)]
pub(crate) struct Photo {
    pub(crate) id: i64,
    pub(crate) content_type: String,
    /// In bytes.
    pub(crate) size: i64,
    pub(crate) created_at: Time,
}

/// Where the content of a photo is.
#[derive(Clone, Debug, PartialEq)]
pub(crate) struct StoredPhoto {
    /// The name in the object storage.
    pub(crate) object: String,
    pub(crate) content_type: String,
    pub(crate) size: i64,
}

/// A name that was on the list before, with the values of the latest item (GROCERY-3).
#[derive(Clone, Debug, PartialEq)]
pub(crate) struct Suggestion {
    /// The ID of the latest item.
    pub(crate) id: i64,
    pub(crate) name: String,
    pub(crate) amount: Option<f64>,
    pub(crate) unit: Option<String>,
    /// A category of the list, `None` if it has none.
    pub(crate) category_id: Option<i64>,
    /// `None` if the item has none.
    pub(crate) photo_id: Option<i64>,
}

/// An item that the AI found. It is on no list.
#[derive(Clone, Debug, PartialEq)]
pub(crate) struct DiscoveredItem {
    pub(crate) name: String,
    /// `None` if it has none.
    pub(crate) amount: Option<f64>,
    /// `None` if it has none.
    pub(crate) unit: Option<String>,
}

/// As the model read it. It is not checked, e.g. the name can have any length.
#[derive(Clone, Debug, PartialEq)]
pub(crate) struct Ingredient {
    pub(crate) name: String,
    /// `None` if the recipe has none, e.g. for salt.
    pub(crate) quantity: Option<f64>,
    /// `None` for a number of things, e.g. 2 onions.
    pub(crate) unit: Option<String>,
}

#[derive(Default, Serialize, JsonSchema)]
pub(crate) struct GroceryDetails {
    /// How many lists all users have together, null if this is not known.
    pub(crate) lists: Option<u64>,
    /// How many photos are stored, null if this is not known.
    pub(crate) photos: Option<u64>,
    /// Why the lists can not be read.
    pub(crate) error: Option<String>,
}
