//! All constants of this crate (CODE-1).

use std::time::Duration;

use blcks_database_sqlite::{Migration, migration};
use blcks_endpoint::Permission;

// The module.

/// The name of the database.
pub(crate) const DATABASE: &str = "grocery";

/// Less than for photos, so that lists can still be changed when there is no room for photos. Without a
/// limit, a user could stop the whole node by adding items.
pub(crate) const MIN_FREE_SPACE_FOR_LISTS: u64 = 64 * 1024 * 1024;

/// How long a photo is kept that no item has (GROCERY-7).
pub(crate) const KEEP_UNUSED_PHOTOS: Duration = Duration::from_secs(24 * 60 * 60);
/// How long private lists stay after their owner was deleted (LIST-4).
pub(crate) const KEEP_LISTS: Duration = Duration::from_secs(30 * 24 * 60 * 60);
pub(crate) const CLEAN_UP_INTERVAL: Duration = Duration::from_secs(60 * 60);

pub const DEFAULT_LIMIT: u32 = 50;
pub const MAX_LIMIT: u32 = 100;

// The endpoint for changes.

/// Shorter times, so that tests do not have to wait.
pub(crate) const TESTING: bool = cfg!(any(test, feature = "testing"));
/// How long a client still gets changes after its session ended, or the module was turned off.
pub(crate) const CHECK_INTERVAL: Duration = Duration::from_millis(if TESTING { 20 } else { 5_000 });
/// Connections without any data are closed by others, e.g. proxies.
pub(crate) const KEEP_ALIVE: Duration = Duration::from_millis(if TESTING { 50 } else { 25_000 });

pub(crate) const LISTENING: &str = ": listening\n\n";

// Endpoints.

pub(crate) const PAGE_QUERY: [(&str, &str, &str); 2] = [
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
pub(crate) const LIST_ID: (&str, &str) = ("id", "The ID of the list.");
pub(crate) const ITEM_ID: (&str, &str) = ("id", "The ID of the item.");
pub(crate) const NO_LIST: (u16, &str) = (404, "The user sees no such list.");
pub(crate) const NO_ITEM: (u16, &str) = (404, "The user sees no such item.");
pub(crate) const NO_ROOM: (u16, &str) = (507, "The disk of the node is almost full.");
pub(crate) const NO_PAGE: (u16, &str) = (400, "The page is not valid.");
pub(crate) const UNKNOWN_CATEGORY: (u16, &str) = (422, "The category does not belong to the list.");

pub(crate) const SUCCESS: &str = "It worked.";

// The status has to be known before, so it is set afterwards.
pub(crate) const ANY_STATUS: u16 = 299;

pub(crate) const READ: Permission = Permission::ListsRead;
pub(crate) const WRITE: Permission = Permission::ListsWrite;

pub(crate) const LISTS_PATH: &str = "/lists";
pub(crate) const LIST_PATH: &str = "/lists/{id}";
pub(crate) const LIST_OWNER_PATH: &str = "/lists/{id}/owner";
pub(crate) const INVALID_NAME_OR_ICON: (u16, &str) =
    (400, "The name or the icon is not valid, or the request is.");

pub(crate) const CATEGORIES_PATH: &str = "/lists/{id}/categories";
pub(crate) const CATEGORY_PATH: &str = "/lists/{id}/categories/{categoryId}";
pub(crate) const CATEGORY_ORDER_PATH: &str = "/lists/{id}/categories/order";
pub(crate) const CATEGORY_IDS: [(&str, &str); 2] =
    [LIST_ID, ("categoryId", "The ID of the category.")];
pub(crate) const CATEGORY_EXISTS: (u16, &str) = (
    409,
    "The list has too many categories, or another one with this name.",
);
pub(crate) const NO_CATEGORY: (u16, &str) = (
    404,
    "The user sees no such list, or it has no such category.",
);

pub(crate) const ITEMS_OF_LIST_PATH: &str = "/lists/{id}/items";
pub(crate) const SUGGESTIONS_PATH: &str = "/lists/{id}/suggestions";
pub(crate) const SUGGESTION_PATH: &str = "/lists/{id}/suggestions/{suggestionId}";
pub(crate) const ITEMS_PATH: &str = "/items";
pub(crate) const ITEM_PATH: &str = "/items/{id}";
pub(crate) const ITEM_CATEGORY_PATH: &str = "/items/{id}/category";
pub(crate) const ITEM_CHECK_PATH: &str = "/items/{id}/check";
pub(crate) const INVALID_ITEM: (u16, &str) = (
    400,
    "The name, the amount or the unit is not valid, or the request is.",
);

pub(crate) const CHECKED_QUERY: (&str, &str, &str) = (
    "checked",
    "boolean",
    "Whether the latest bought item of each name that is not to buy is included.",
);

pub(crate) const TEXT_QUERY: (&str, &str, &str) = ("text", "string", "What the names contain.");

// Endpoints for photos.

/// The ID names the content, a new photo has another one.
pub(crate) const NEVER_CHANGES: &str = "private, max-age=31536000, immutable";

pub(crate) const FILES_PATH: &str = "/files";
pub(crate) const FILE_PATH: &str = "/files/{id}";
pub(crate) const THUMBNAIL_PATH: &str = "/files/{id}/thumbnail";
pub(crate) const DISCOVER_PATH: &str = "/files/{id}/discover/items";
pub(crate) const FEATURES_PATH: &str = "/features";
pub(crate) const ITEM_PHOTO_PATH: &str = "/items/{id}/photo";
pub(crate) const ITEM_PHOTO_CONTENT_PATH: &str = "/items/{id}/photo/{fileId}";
pub(crate) const PHOTO_ID: (&str, &str) = ("id", "The ID of the photo.");
pub(crate) const NO_PHOTO: (u16, &str) = (
    404,
    "The user uploaded no such photo, or it can not be read.",
);
pub(crate) const BUSY: (u16, &str) = (
    503,
    "Too many small copies are made right now, or the token can not be checked. Try again after the \
         seconds of `Retry-After`.",
);

// Changes.

/// How many changes are kept for a client that is slower than the changes.
pub(crate) const CHANGES_BUFFER: usize = 256;

// Items that the AI finds.

/// Each photo costs money.
pub(crate) const MAX_DISCOVERIES: usize = 30;
pub(crate) const DISCOVERY_PERIOD: Duration = Duration::from_secs(60 * 60);

/// The rest is left out.
pub(crate) const MAX_DISCOVERED_ITEMS: usize = 100;

pub(crate) const TEMPERATURES: [&str; 5] = ["kalt", "warm", "heiß", "heiss", "lauwarm"];

// Images.

/// Pixels of the longer side.
pub(crate) const MAX_IMAGE_SIZE: u32 = 2048;
/// A camera makes at most some ten. Each one is a pass over the whole image.
pub(crate) const MAX_JPEG_SCANS: usize = 100;
pub(crate) const MAX_GIF_FRAMES: usize = 1000;
/// Enough for the largest image with 16 bits for each color.
pub(crate) const MAX_DECODED: u64 = 64 * 1024 * 1024;
pub(crate) const JPEG_QUALITY: u8 = 80;

pub(crate) const JPEG: &str = "image/jpeg";

pub(crate) const PNG_START: usize = 8;
/// The image, its colors and its frames.
pub(crate) const PNG_KEPT: [&[u8; 4]; 15] = [
    b"IHDR", b"PLTE", b"IDAT", b"IEND", b"tRNS", b"cHRM", b"gAMA", b"iCCP", b"sRGB", b"sBIT",
    b"cICP", b"pHYs", b"acTL", b"fcTL", b"fdAT",
];

pub(crate) const WEBP_START: usize = 12;
pub(crate) const WEBP_EXIF: u8 = 0x08;
pub(crate) const WEBP_XMP: u8 = 0x04;
/// The image, its colors and its frames.
pub(crate) const WEBP_KEPT: [&[u8; 4]; 7] = [
    b"VP8X", b"VP8 ", b"VP8L", b"ALPH", b"ANIM", b"ANMF", b"ICCP",
];

// Questions for the AI.

/// Found with photos of real recipes.
pub(crate) const PROMPT: &str = include_str!("ingredients_prompt.txt");

pub(crate) const RECOGNITION_TIMEOUT: Duration = Duration::from_secs(90);

// Photos.

/// Contains the photos, next to the database.
pub(crate) const PHOTO_DIRECTORY: &str = "photos";

/// In bytes.
pub const MAX_PHOTO_SIZE: u64 = 10 * 1024 * 1024;
/// The longer side of the small copies in pixels.
pub(crate) const SIZES: [u32; 4] = [128, 256, THUMBNAIL_SIZE, 1024];
pub const THUMBNAIL_SIZE: u32 = 480;
/// So that the lists can still be changed when there are too many photos.
pub(crate) const MIN_FREE_SPACE_FOR_PHOTOS: u64 = 256 * 1024 * 1024;
/// Copies that are made or waited for at the same time.
pub(crate) const MAX_WAITING: usize = 8;

pub(crate) const CONTENT_PART: &str = "content";
/// Exists if no copies can be made, so that it is not tried again.
pub(crate) const NO_COPY: &str = "no-copy";

pub(crate) const PHOTO_PAGE: usize = if cfg!(test) { 2 } else { 1000 };

// The database.

pub(crate) const MIGRATIONS: &[Migration] = &[
    migration!("V1__create_lists"),
    migration!("V2__create_photos"),
    migration!("V3__create_users"),
];

/// The lists that a user sees (LIST-2). The user always is the first parameter.
pub(crate) const VISIBLE: &str = "deleted_at IS NULL AND (owner = ?1 OR shared = 1)";
/// The items and categories on these lists.
pub(crate) const ON_VISIBLE: &str = "deleted_at IS NULL AND list_id IN \
                          (SELECT id FROM lists WHERE deleted_at IS NULL AND (owner = ?1 OR shared = 1))";
/// In the order of `Item::read`.
pub(crate) const ITEM_COLUMNS: &str =
    "id, list_id, name, amount, unit, category_id, checked_at, created_at, updated_at, photo_id";

pub(crate) const SHOWN_ITEMS_SQL: &str = "
    WITH to_buy AS (
        SELECT * FROM items WHERE list_id = ?1 AND deleted_at IS NULL AND checked_at IS NULL
    ), bought AS (
        SELECT id, row_number() OVER (PARTITION BY name_key ORDER BY checked_at DESC, id DESC) AS number
        FROM items
        WHERE ?2 AND list_id = ?1 AND deleted_at IS NULL AND checked_at IS NOT NULL
            AND name_key NOT IN (SELECT name_key FROM to_buy)
    ), shown AS (
        SELECT * FROM to_buy
        UNION ALL
        SELECT * FROM items WHERE id IN (SELECT id FROM bought WHERE number = 1)
    )";

pub(crate) const SUGGESTIONS_SQL: &str = "
    WITH named AS (
        SELECT *, row_number() OVER (PARTITION BY name_key ORDER BY id DESC) AS number,
            count(*) OVER (PARTITION BY name_key) AS times
        FROM items
        WHERE list_id = ?1 AND deleted_at IS NULL AND instr(name_key, ?2) > 0
            AND name_key NOT IN (
                SELECT name_key FROM items
                WHERE list_id = ?1 AND deleted_at IS NULL AND checked_at IS NULL
            )
    )";

// This only runs from time to time, so a photo can be a bit older than that.
pub(crate) const UNUSED_PHOTOS_SQL: &str = "
    UPDATE photos SET unused_since = CASE
        WHEN id IN (SELECT photo_id FROM items WHERE photo_id IS NOT NULL AND deleted_at IS NULL)
        THEN NULL ELSE coalesce(unused_since, ?1) END";

// The first list.

pub(crate) const DEFAULT_CATEGORIES: [(&str, &str, &str); 9] = [
    ("Fruit & vegetables", "Obst & Gemüse", "🥦"),
    ("Bakery", "Backwaren", "🥖"),
    ("Dairy & eggs", "Milchprodukte & Eier", "🧀"),
    ("Meat & fish", "Fleisch & Fisch", "🥩"),
    ("Pantry", "Vorräte", "🥫"),
    ("Frozen", "Tiefkühlkost", "🧊"),
    ("Drinks", "Getränke", "🥤"),
    ("Household", "Haushalt", "🧻"),
    ("Other", "Sonstiges", "🛒"),
];

// Limits of the values.

pub(crate) const MAX_LIST_NAME: usize = 64;
pub(crate) const MAX_ITEM_NAME: usize = 128;
pub(crate) const MAX_CATEGORY_NAME: usize = 32;
pub(crate) const MAX_UNIT: usize = 16;
pub(crate) const MAX_CATEGORIES: usize = 30;
/// That a user has themselves.
pub(crate) const MAX_LISTS: i64 = 100;
/// To buy on a list. The history has no limit, because old lists would stop working.
pub(crate) const MAX_ITEMS: i64 = 1000;
/// In thousandths.
pub(crate) const MAX_AMOUNT: i64 = 9_999_999_999;
/// Some emojis consist of many characters, e.g. a family.
pub(crate) const MAX_ICON: usize = 32;

pub(crate) const KEYCAP: char = '\u{20E3}';
