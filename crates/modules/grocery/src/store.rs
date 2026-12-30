//! Reads and changes the lists in the database. Each function checks who sees and changes what (LIST-2),
//! so that nothing else has to.

use std::collections::HashSet;

use blcks_database_sqlite::{Migration, migration};
use blcks_module::BoxError;
use rusqlite::types::{FromSql, FromSqlResult, ValueRef};
use rusqlite::{Connection, OptionalExtension, Row, ffi};
use schemars::JsonSchema;
use serde::{Serialize, Serializer, ser};
use time::OffsetDateTime;
use time::macros::format_description;

use crate::texts::{self, Language, Text};
use crate::values::{
    CategoryValues, CheckedItem, ListValues, MAX_CATEGORIES, MAX_ITEMS, MAX_LISTS, name_key,
};
use crate::{GroceryError, Page, PageRequest};

pub(crate) const MIGRATIONS: &[Migration] = &[
    migration!("V1__create_lists"),
    migration!("V2__create_photos"),
    migration!("V3__create_users"),
];

/// The lists that a user sees (LIST-2). The user always is the first parameter.
const VISIBLE: &str = "deleted_at IS NULL AND (owner = ?1 OR shared = 1)";
/// The items and categories on these lists.
const ON_VISIBLE: &str = "deleted_at IS NULL AND list_id IN \
                          (SELECT id FROM lists WHERE deleted_at IS NULL AND (owner = ?1 OR shared = 1))";
/// In the order of `Item::read`.
const ITEM: &str =
    "id, list_id, name, amount, unit, category_id, checked_at, created_at, updated_at, photo_id";

/// Milliseconds since 1970, sent as text, e.g. `2026-10-29T08:00:00.000Z`.
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, JsonSchema)]
#[schemars(inline, transparent)]
pub struct Time(#[schemars(with = "String")] pub(crate) i64);

impl Serialize for Time {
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

impl FromSql for Time {
    fn column_result(value: ValueRef<'_>) -> FromSqlResult<Self> {
        i64::column_result(value).map(Self)
    }
}

/// As one user sees it.
#[derive(Clone, Debug, PartialEq, Serialize, JsonSchema)]
#[serde(rename_all = "camelCase")]
#[schemars(rename = "GroceryListResponse")]
pub struct List {
    pub id: i64,
    pub name: String,
    /// Whether everybody who can log in sees and changes the list.
    pub shared: bool,
    /// Whether it belongs to the user, who then can rename, share and delete it.
    pub mine: bool,
    /// Whether the owner was deleted, so that an administrator can make another user the owner. Missing if not.
    #[serde(skip_serializing_if = "std::ops::Not::not")]
    pub owner_deleted: bool,
    /// How many items are to buy.
    pub items: i64,
    /// One emoji, null for none.
    pub icon: Option<String>,
    pub created_at: Time,
    /// Null until it is changed.
    pub updated_at: Option<Time>,
}

#[derive(Clone, Debug, PartialEq, Serialize, JsonSchema)]
#[schemars(rename = "GroceryCategoryResponse")]
pub struct Category {
    pub id: i64,
    pub name: String,
    /// One emoji, null for none.
    pub icon: Option<String>,
}

#[derive(Clone, Debug, PartialEq, Serialize, JsonSchema)]
#[serde(rename_all = "camelCase")]
#[schemars(rename = "GroceryItemResponse")]
pub struct Item {
    pub id: i64,
    pub list_id: i64,
    pub name: String,
    pub amount: Option<f64>,
    pub unit: Option<String>,
    /// A category of its list, null for none.
    pub category_id: Option<i64>,
    pub created_at: Time,
    /// Null until it is changed.
    pub updated_at: Option<Time>,
    /// When it was bought, missing while it is to buy.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub checked_at: Option<Time>,
    /// Missing if it has none (GROCERY-4).
    #[serde(skip_serializing_if = "Option::is_none")]
    pub photo_id: Option<i64>,
}

/// A photo that a user uploaded.
#[derive(Clone, Debug, PartialEq)]
pub struct Photo {
    pub id: i64,
    pub content_type: String,
    /// In bytes.
    pub size: i64,
    pub created_at: Time,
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
#[derive(Clone, Debug, PartialEq, Serialize, JsonSchema)]
#[serde(rename_all = "camelCase")]
#[schemars(rename = "GrocerySuggestionResponse")]
pub struct Suggestion {
    /// The ID of the latest item.
    pub id: i64,
    pub name: String,
    pub amount: Option<f64>,
    pub unit: Option<String>,
    /// A category of the list, null for none.
    pub category_id: Option<i64>,
    /// Missing if the item has none.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub photo_id: Option<i64>,
}

impl List {
    /// The user and the ID of the list, or null for all.
    fn select(condition: &str) -> String {
        format!(
            "SELECT id, name, shared, owner = ?1, icon, created_at, updated_at,
                (SELECT count(*) FROM items
                 WHERE list_id = lists.id AND deleted_at IS NULL AND checked_at IS NULL),
                EXISTS (SELECT 1 FROM users WHERE name = lists.owner AND missing_since IS NOT NULL)
             FROM lists WHERE {VISIBLE} {condition}"
        )
    }

    fn read(row: &Row) -> rusqlite::Result<Self> {
        Ok(Self {
            id: row.get(0)?,
            name: row.get(1)?,
            shared: row.get(2)?,
            mine: row.get(3)?,
            icon: row.get(4)?,
            created_at: row.get(5)?,
            updated_at: row.get(6)?,
            items: row.get(7)?,
            owner_deleted: row.get(8)?,
        })
    }
}

impl Category {
    fn read(row: &Row) -> rusqlite::Result<Self> {
        Ok(Self {
            id: row.get(0)?,
            name: row.get(1)?,
            icon: row.get(2)?,
        })
    }
}

impl Item {
    fn read(row: &Row) -> rusqlite::Result<Self> {
        Ok(Self {
            id: row.get(0)?,
            list_id: row.get(1)?,
            name: row.get(2)?,
            amount: amount(row, 3)?,
            unit: row.get(4)?,
            category_id: row.get(5)?,
            checked_at: row.get(6)?,
            created_at: row.get(7)?,
            updated_at: row.get(8)?,
            photo_id: row.get(9)?,
        })
    }
}

fn amount(row: &Row, column: usize) -> rusqlite::Result<Option<f64>> {
    let thousandths: Option<i64> = row.get(column)?;
    Ok(thousandths.map(|amount| amount as f64 / 1000.0))
}

fn found<T>(value: Option<T>) -> Result<T, BoxError> {
    value.ok_or_else(|| GroceryError::NotFound.into())
}

/// Names are unique, so a change fails if another one has the same name.
fn unique<T>(result: rusqlite::Result<T>, taken: &'static Text) -> Result<T, BoxError> {
    result.map_err(|error| match &error {
        rusqlite::Error::SqliteFailure(failure, _)
            if failure.extended_code.get() == ffi::SQLITE_CONSTRAINT_UNIQUE =>
        {
            GroceryError::Exists(taken).into()
        }
        _ => error.into(),
    })
}

/// Fails if the user does not see the list (LIST-2).
fn check_visible(connection: &Connection, user: &str, list: i64) -> Result<(), BoxError> {
    let select = format!("SELECT 1 FROM lists WHERE {VISIBLE} AND id = ?2");
    found(
        (connection.prepare_cached(&select)?)
            .query_row((user, list), |_| Ok(()))
            .optional()?,
    )
}

pub(crate) fn count_lists(connection: &Connection) -> Result<u64, BoxError> {
    let count = "SELECT count(*) FROM lists WHERE deleted_at IS NULL";
    let count: i64 = connection.query_row(count, [], |row| row.get(0))?;
    Ok(count.unsigned_abs())
}

/// Sorted by their names.
pub(crate) fn lists(
    connection: &Connection,
    user: &str,
    page: PageRequest,
) -> Result<Page<List>, BoxError> {
    let total = format!("SELECT count(*) FROM lists WHERE {VISIBLE}");
    let total = connection.query_row(&total, [user], |row| row.get(0))?;
    let mut select =
        connection.prepare_cached(&List::select("ORDER BY name, id LIMIT ?2 OFFSET ?3"))?;
    let lists = select.query_map((user, page.limit, page.offset), List::read)?;
    Ok(page.of(lists.collect::<Result<_, _>>()?, total))
}

pub(crate) fn list(connection: &Connection, user: &str, id: i64) -> Result<List, BoxError> {
    let mut select = connection.prepare_cached(&List::select("AND id = ?2"))?;
    found(select.query_row((user, id), List::read).optional()?)
}

/// Whether a change of the list matters to the user. Also true for a list that they saw until it was
/// deleted (LIST-3).
pub(crate) fn sees_changes(connection: &Connection, user: &str, id: i64) -> Result<bool, BoxError> {
    let select = "SELECT 1 FROM lists WHERE id = ?2 AND (owner = ?1 OR shared = 1)";
    Ok(connection.prepare_cached(select)?.exists((user, id))?)
}

/// Whether the user has or had a list, also if it was deleted (LIST-1).
pub(crate) fn had_list(connection: &Connection, user: &str) -> Result<bool, BoxError> {
    let select = "SELECT 1 FROM lists WHERE owner = ?1";
    Ok(connection.prepare_cached(select)?.exists([user])?)
}

/// Fails if the user can not have another list.
fn check_count(connection: &Connection, user: &str) -> Result<(), BoxError> {
    let count = "SELECT count(*) FROM lists WHERE owner = ?1 AND deleted_at IS NULL";
    if connection.query_row(count, [user], |row| row.get::<_, i64>(0))? >= MAX_LISTS {
        return Err(GroceryError::Full(&texts::TOO_MANY_LISTS).into());
    }
    Ok(())
}

/// Starts with the default categories (GROCERY-5).
pub(crate) fn insert_list(
    connection: &Connection,
    user: &str,
    values: &ListValues,
    language: Language,
    now: i64,
) -> Result<List, BoxError> {
    check_count(connection, user)?;
    let insert =
        "INSERT INTO lists (owner, name, shared, icon, created_at) VALUES (?1, ?2, ?3, ?4, ?5)";
    let inserted = connection.execute(
        insert,
        (user, &values.name, values.shared, &values.icon, now),
    );
    unique(inserted, &texts::LIST_EXISTS)?;
    let id = connection.last_insert_rowid();
    for (position, (name, icon)) in texts::default_categories(language).enumerate() {
        insert_category_at(connection, id, name, Some(icon), position as i64, now)?;
    }
    list(connection, user, id)
}

/// Also returns whether others saw the list until now.
pub(crate) fn update_list(
    connection: &Connection,
    user: &str,
    id: i64,
    values: &ListValues,
    now: i64,
) -> Result<(List, bool), BoxError> {
    let old = list(connection, user, id)?;
    // The names of all lists of the owner are unique, so others would find out the names of the private
    // ones by renaming a shared one.
    if !old.mine && (values.name != old.name || values.shared != old.shared) {
        return Err(GroceryError::NotOwner.into());
    }
    let update = format!(
        "UPDATE lists SET name = ?3, shared = ?4, icon = ?5, updated_at = CASE
            WHEN name IS NOT ?3 OR shared IS NOT ?4 OR icon IS NOT ?5 THEN ?6 ELSE updated_at END
         WHERE {VISIBLE} AND id = ?2"
    );
    let updated = connection.execute(
        &update,
        (user, id, &values.name, values.shared, &values.icon, now),
    );
    unique(updated, &texts::LIST_EXISTS)?;
    Ok((list(connection, user, id)?, old.shared && !values.shared))
}

/// Also deletes everything on the list. Only the owner can do this (LIST-2).
pub(crate) fn delete_list(
    connection: &Connection,
    user: &str,
    id: i64,
    now: i64,
) -> Result<(), BoxError> {
    let delete =
        "UPDATE lists SET deleted_at = ?3 WHERE deleted_at IS NULL AND owner = ?1 AND id = ?2";
    if connection.execute(delete, (user, id, now))? == 0 {
        return Err(GroceryError::NotFound.into());
    }
    for table in ["items", "categories"] {
        let delete =
            format!("UPDATE {table} SET deleted_at = ?2 WHERE list_id = ?1 AND deleted_at IS NULL");
        connection.execute(&delete, (id, now))?;
    }
    Ok(())
}

/// Remembers whether somebody is a user of the cluster. Who logs in without being one is an administrator.
pub(crate) fn set_user(connection: &Connection, name: &str, is_user: bool) -> Result<(), BoxError> {
    let change = if is_user {
        "INSERT INTO users (name) VALUES (?1) ON CONFLICT (name) DO UPDATE SET missing_since = NULL"
    } else {
        "DELETE FROM users WHERE name = ?1"
    };
    connection.execute(change, [name])?;
    Ok(())
}

/// Everybody who has a list or is known as a user.
pub(crate) fn owners(connection: &Connection) -> Result<Vec<String>, BoxError> {
    let select = "SELECT owner FROM lists WHERE deleted_at IS NULL UNION SELECT name FROM users";
    let mut select = connection.prepare(select)?;
    let owners = select.query_map([], |row| row.get(0))?;
    Ok(owners.collect::<Result<_, _>>()?)
}

/// Remembers that a user was deleted, and returns whether this was noticed at least this time ago (LIST-4).
/// Has no effect for administrators, for whom this is never true.
pub(crate) fn set_missing(
    connection: &Connection,
    user: &str,
    keep_for: i64,
    now: i64,
) -> Result<bool, BoxError> {
    let update = "UPDATE users SET missing_since = coalesce(missing_since, ?2) WHERE name = ?1";
    connection.execute(update, (user, now))?;
    let is_over = "SELECT 1 FROM users WHERE name = ?1 AND missing_since <= ?2";
    Ok((connection.prepare(is_over)?).exists((user, now - keep_for))?)
}

/// Afterwards, nobody uses the photos of the user anymore that were on these lists, so they are deleted with the
/// other ones.
pub(crate) fn delete_private_lists(
    connection: &Connection,
    user: &str,
    now: i64,
) -> Result<(), BoxError> {
    let private = "SELECT id FROM lists WHERE owner = ?1 AND shared = 0 AND deleted_at IS NULL";
    let mut private = connection.prepare(private)?;
    let lists = private.query_map([user], |row| row.get(0))?;
    for list in lists.collect::<Result<Vec<i64>, _>>()? {
        delete_list(connection, user, list, now)?;
    }
    // Photos that are still on a list of others stay.
    connection.execute(
        "UPDATE photos SET unused_since = 0 WHERE owner = ?1",
        [user],
    )?;
    Ok(())
}

/// The owner of a shared list, if they were deleted (LIST-4).
pub(crate) fn deleted_owner(connection: &Connection, id: i64) -> Result<String, BoxError> {
    let select = "SELECT owner, EXISTS (SELECT 1 FROM users WHERE name = owner AND missing_since IS NOT NULL)
                  FROM lists WHERE id = ?1 AND shared = 1 AND deleted_at IS NULL";
    let owner = connection.query_row(select, [id], |row| Ok((row.get(0)?, row.get(1)?)));
    match found(owner.optional()?)? {
        (owner, true) => Ok(owner),
        (_, false) => Err(GroceryError::Exists(&texts::OWNER_EXISTS).into()),
    }
}

/// Only if the owner is still the old one.
pub(crate) fn set_owner(
    connection: &Connection,
    user: &str,
    id: i64,
    (old, new): (&str, &str),
    now: i64,
) -> Result<List, BoxError> {
    check_count(connection, new)?;
    let update = "UPDATE lists SET owner = ?3, updated_at = ?4
                  WHERE id = ?1 AND owner = ?2 AND shared = 1 AND deleted_at IS NULL";
    let updated = unique(
        connection.execute(update, (id, old, new, now)),
        &texts::OWNER_HAS_LIST,
    )?;
    if updated == 0 {
        return Err(GroceryError::NotFound.into());
    }
    list(connection, user, id)
}

/// The items to buy, by the order of their categories (GROCERY-5). With `checked`, also the latest bought
/// item of each name that is not to buy (GROCERY-2).
pub(crate) fn items(
    connection: &Connection,
    user: &str,
    list: i64,
    checked: bool,
    page: PageRequest,
) -> Result<Page<Item>, BoxError> {
    check_visible(connection, user, list)?;
    const SHOWN: &str = "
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
    let total = format!("{SHOWN} SELECT count(*) FROM shown");
    let total = connection.query_row(&total, (list, checked), |row| row.get(0))?;
    let mut select = connection.prepare_cached(&format!(
        "{SHOWN} SELECT {ITEM} FROM shown
         ORDER BY (SELECT position FROM categories
                   WHERE id = shown.category_id AND deleted_at IS NULL) NULLS LAST,
             checked_at IS NOT NULL, checked_at DESC, id
         LIMIT ?3 OFFSET ?4"
    ))?;
    let items = select.query_map((list, checked, page.limit, page.offset), Item::read)?;
    Ok(page.of(items.collect::<Result<_, _>>()?, total))
}

/// Also one that was bought.
pub(crate) fn item(connection: &Connection, user: &str, id: i64) -> Result<Item, BoxError> {
    let select = format!("SELECT {ITEM} FROM items WHERE {ON_VISIBLE} AND id = ?2");
    let mut select = connection.prepare_cached(&select)?;
    found(select.query_row((user, id), Item::read).optional()?)
}

/// Fails if a new item can not be on the list, or can not have the category.
pub(crate) fn check_place(
    connection: &Connection,
    user: &str,
    list: i64,
    category: Option<i64>,
) -> Result<(), BoxError> {
    match check_visible(connection, user, list) {
        Err(error) if is_not_found(&error) => {
            Err(GroceryError::Unknown(&texts::UNKNOWN_LIST).into())
        }
        Err(error) => Err(error),
        Ok(_) => check_category(connection, list, category),
    }
}

pub(crate) fn insert_item(
    connection: &Connection,
    user: &str,
    list: i64,
    values: &CheckedItem,
    now: i64,
) -> Result<Item, BoxError> {
    check_place(connection, user, list, values.category_id)?;
    let count = "SELECT count(*) FROM items
                 WHERE list_id = ?1 AND deleted_at IS NULL AND checked_at IS NULL";
    if connection.query_row(count, [list], |row| row.get::<_, i64>(0))? >= MAX_ITEMS {
        return Err(GroceryError::Full(&texts::TOO_MANY_ITEMS).into());
    }
    let key = name_key(&values.name);
    let latest = "SELECT category_id, photo_id FROM items
                  WHERE list_id = ?1 AND name_key = ?2 AND deleted_at IS NULL ORDER BY id DESC LIMIT 1";
    let latest = connection.query_row(latest, (list, &key), |row| Ok((row.get(0)?, row.get(1)?)));
    // Neither of them was deleted, because the item would not have it anymore.
    let (category, photo): (Option<i64>, Option<i64>) = latest.optional()?.unwrap_or_default();
    let category = values.category_id.or(category);
    let insert =
        "INSERT INTO items (list_id, owner, name, name_key, amount, unit, category_id, photo_id, created_at)
                  VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9)";
    let (amount, unit) = (values.amount, &values.unit);
    connection.execute(
        insert,
        (
            list,
            user,
            &values.name,
            &key,
            amount,
            unit,
            category,
            photo,
            now,
        ),
    )?;
    item(connection, user, connection.last_insert_rowid())
}

fn is_not_found(error: &BoxError) -> bool {
    matches!(error.downcast_ref(), Some(GroceryError::NotFound))
}

pub(crate) fn update_item(
    connection: &Connection,
    user: &str,
    id: i64,
    values: &CheckedItem,
    now: i64,
) -> Result<Item, BoxError> {
    let list = item(connection, user, id)?.list_id;
    check_category(connection, list, values.category_id)?;
    let update =
        "UPDATE items SET name = ?2, name_key = ?3, amount = ?4, unit = ?5, category_id = ?6,
                      updated_at = CASE WHEN name IS NOT ?2 OR amount IS NOT ?4 OR unit IS NOT ?5
                          OR category_id IS NOT ?6 THEN ?7 ELSE updated_at END
                  WHERE id = ?1";
    let (key, category) = (name_key(&values.name), values.category_id);
    let (amount, unit) = (values.amount, &values.unit);
    connection.execute(update, (id, &values.name, key, amount, unit, category, now))?;
    item(connection, user, id)
}

pub(crate) fn set_category(
    connection: &Connection,
    user: &str,
    id: i64,
    category: Option<i64>,
    now: i64,
) -> Result<Item, BoxError> {
    let list = item(connection, user, id)?.list_id;
    check_category(connection, list, category)?;
    let update = "UPDATE items SET category_id = ?2,
                      updated_at = CASE WHEN category_id IS NOT ?2 THEN ?3 ELSE updated_at END
                  WHERE id = ?1";
    connection.execute(update, (id, category, now))?;
    item(connection, user, id)
}

/// The item was bought, and stays in the history of the list (GROCERY-2).
pub(crate) fn check_item(
    connection: &Connection,
    user: &str,
    id: i64,
    now: i64,
) -> Result<Item, BoxError> {
    let update = format!(
        "UPDATE items SET checked_at = ?3, updated_at = ?3
         WHERE {ON_VISIBLE} AND id = ?2 AND checked_at IS NULL"
    );
    if connection.execute(&update, (user, id, now))? == 0 {
        return Err(GroceryError::NotFound.into());
    }
    item(connection, user, id)
}

/// Returns the list of the item.
pub(crate) fn delete_item(
    connection: &Connection,
    user: &str,
    id: i64,
    now: i64,
) -> Result<i64, BoxError> {
    let list = item(connection, user, id)?.list_id;
    connection.execute("UPDATE items SET deleted_at = ?2 WHERE id = ?1", (id, now))?;
    Ok(list)
}

/// The names of earlier items that contain the text, without those to buy (GROCERY-3). First the names that
/// were used most, and then the latest ones.
pub(crate) fn suggestions(
    connection: &Connection,
    user: &str,
    list: i64,
    text: &str,
    page: PageRequest,
) -> Result<Page<Suggestion>, BoxError> {
    check_visible(connection, user, list)?;
    const SUGGESTED: &str = "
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
    let text = name_key(text);
    let total = format!("{SUGGESTED} SELECT count(*) FROM named WHERE number = 1");
    let total = connection.query_row(&total, (list, &text), |row| row.get(0))?;
    let mut select = connection.prepare_cached(&format!(
        "{SUGGESTED} SELECT id, name, amount, unit, category_id, photo_id FROM named WHERE number = 1
         ORDER BY times DESC, created_at DESC, id LIMIT ?3 OFFSET ?4"
    ))?;
    let read = |row: &Row| {
        Ok(Suggestion {
            id: row.get(0)?,
            name: row.get(1)?,
            amount: amount(row, 2)?,
            unit: row.get(3)?,
            category_id: row.get(4)?,
            photo_id: row.get(5)?,
        })
    };
    let suggestions = select.query_map((list, &text, page.limit, page.offset), read)?;
    Ok(page.of(suggestions.collect::<Result<_, _>>()?, total))
}

pub(crate) fn count_photos(connection: &Connection) -> Result<u64, BoxError> {
    let count: i64 = connection.query_row("SELECT count(*) FROM photos", [], |row| row.get(0))?;
    Ok(count.unsigned_abs())
}

pub(crate) fn insert_photo(
    connection: &Connection,
    user: &str,
    photo: &StoredPhoto,
    now: i64,
) -> Result<Photo, BoxError> {
    let StoredPhoto {
        object,
        content_type,
        size,
    } = photo;
    let insert = "INSERT INTO photos (object, owner, content_type, size, created_at, unused_since)
         VALUES (?1, ?2, ?3, ?4, ?5, ?5)";
    connection.execute(insert, (object, user, content_type, size, now))?;
    Ok(Photo {
        id: connection.last_insert_rowid(),
        content_type: content_type.clone(),
        size: *size,
        created_at: Time(now),
    })
}

fn read_photo(row: &Row) -> rusqlite::Result<StoredPhoto> {
    Ok(StoredPhoto {
        object: row.get(0)?,
        content_type: row.get(1)?,
        size: row.get(2)?,
    })
}

/// Only one that the user uploaded, also if no item has it.
pub(crate) fn own_photo(
    connection: &Connection,
    user: &str,
    id: i64,
) -> Result<StoredPhoto, BoxError> {
    let select = "SELECT object, content_type, size FROM photos WHERE owner = ?1 AND id = ?2";
    let mut select = connection.prepare_cached(select)?;
    found(select.query_row((user, id), read_photo).optional()?)
}

/// The photo of an item that the user sees (GROCERY-4).
pub(crate) fn item_photo(
    connection: &Connection,
    user: &str,
    item: i64,
    id: i64,
) -> Result<StoredPhoto, BoxError> {
    let select = format!(
        "SELECT object, content_type, size FROM photos
         WHERE id = (SELECT photo_id FROM items WHERE {ON_VISIBLE} AND id = ?2) AND id = ?3"
    );
    let mut select = connection.prepare_cached(&select)?;
    found(select.query_row((user, item, id), read_photo).optional()?)
}

/// `None` removes the photo of the item. A photo can only be used by who uploaded it, because its ID is
/// easy to guess.
pub(crate) fn set_photo(
    connection: &Connection,
    user: &str,
    id: i64,
    photo: Option<i64>,
    now: i64,
) -> Result<Item, BoxError> {
    item(connection, user, id)?;
    if let Some(photo) = photo {
        match own_photo(connection, user, photo) {
            Err(error) if is_not_found(&error) => {
                return Err(GroceryError::Unknown(&texts::NOT_A_PHOTO).into());
            }
            found => found?,
        };
    }
    let update = "UPDATE items SET photo_id = ?2,
                      updated_at = CASE WHEN photo_id IS NOT ?2 THEN ?3 ELSE updated_at END
                  WHERE id = ?1";
    connection.execute(update, (id, photo, now))?;
    item(connection, user, id)
}

/// Deletes the photos that no item had for this time (GROCERY-7). Returns their objects.
pub(crate) fn delete_unused_photos(
    connection: &Connection,
    keep_for: i64,
    now: i64,
) -> Result<Vec<String>, BoxError> {
    // This only runs from time to time, so a photo can be a bit older than that.
    const UPDATE: &str = "
        UPDATE photos SET unused_since = CASE
            WHEN id IN (SELECT photo_id FROM items WHERE photo_id IS NOT NULL AND deleted_at IS NULL)
            THEN NULL ELSE coalesce(unused_since, ?1) END";
    connection.execute(UPDATE, [now])?;
    let delete = "DELETE FROM photos WHERE unused_since <= ?1 RETURNING object";
    let mut delete = connection.prepare(delete)?;
    let objects = delete.query_map([now - keep_for], |row| row.get(0))?;
    Ok(objects.collect::<Result<_, _>>()?)
}

/// The objects of all photos.
pub(crate) fn photo_objects(connection: &Connection) -> Result<HashSet<String>, BoxError> {
    let mut select = connection.prepare("SELECT object FROM photos")?;
    let objects = select.query_map([], |row| row.get(0))?;
    Ok(objects.collect::<Result<_, _>>()?)
}

/// Deletes all bought items with the name of this one (GROCERY-3).
pub(crate) fn forget(
    connection: &Connection,
    user: &str,
    list: i64,
    id: i64,
    now: i64,
) -> Result<(), BoxError> {
    let key = format!("SELECT name_key FROM items WHERE {ON_VISIBLE} AND list_id = ?2 AND id = ?3");
    let key = connection.query_row(&key, (user, list, id), |row| row.get::<_, String>(0));
    let key = found(key.optional()?)?;
    let delete = "UPDATE items SET deleted_at = ?3
                  WHERE list_id = ?1 AND name_key = ?2 AND checked_at IS NOT NULL AND deleted_at IS NULL";
    if connection.execute(delete, (list, key, now))? == 0 {
        return Err(GroceryError::NotFound.into());
    }
    Ok(())
}

/// In their order (GROCERY-5).
pub(crate) fn categories(
    connection: &Connection,
    user: &str,
    list: i64,
    page: PageRequest,
) -> Result<Page<Category>, BoxError> {
    check_visible(connection, user, list)?;
    let total = "SELECT count(*) FROM categories WHERE list_id = ?1 AND deleted_at IS NULL";
    let total = connection.query_row(total, [list], |row| row.get(0))?;
    let mut select = connection.prepare_cached(
        "SELECT id, name, icon FROM categories WHERE list_id = ?1 AND deleted_at IS NULL
         ORDER BY position, id LIMIT ?2 OFFSET ?3",
    )?;
    let categories = select.query_map((list, page.limit, page.offset), Category::read)?;
    Ok(page.of(categories.collect::<Result<_, _>>()?, total))
}

/// The new one is the last one of the list.
pub(crate) fn insert_category(
    connection: &Connection,
    user: &str,
    list: i64,
    values: &CategoryValues,
    now: i64,
) -> Result<Category, BoxError> {
    check_visible(connection, user, list)?;
    let existing = "SELECT count(*), coalesce(max(position) + 1, 0) FROM categories
                    WHERE list_id = ?1 AND deleted_at IS NULL";
    let existing = connection.query_row(existing, [list], |row| Ok((row.get(0)?, row.get(1)?)));
    let (count, position): (i64, i64) = existing?;
    if count >= MAX_CATEGORIES as i64 {
        return Err(GroceryError::Full(&texts::TOO_MANY_CATEGORIES).into());
    }
    let icon = values.icon.as_deref();
    insert_category_at(connection, list, &values.name, icon, position, now)?;
    Ok(Category {
        id: connection.last_insert_rowid(),
        name: values.name.clone(),
        icon: values.icon.clone(),
    })
}

fn insert_category_at(
    connection: &Connection,
    list: i64,
    name: &str,
    icon: Option<&str>,
    position: i64,
    now: i64,
) -> Result<(), BoxError> {
    let mut insert = connection.prepare_cached(
        "INSERT INTO categories (list_id, name, name_key, icon, position, created_at)
         VALUES (?1, ?2, ?3, ?4, ?5, ?6)",
    )?;
    let inserted = insert.execute((list, name, name_key(name), icon, position, now));
    unique(inserted, &texts::CATEGORY_EXISTS)?;
    Ok(())
}

pub(crate) fn update_category(
    connection: &Connection,
    user: &str,
    list: i64,
    id: i64,
    values: &CategoryValues,
    now: i64,
) -> Result<Category, BoxError> {
    let update = format!(
        "UPDATE categories SET name = ?4, name_key = ?5, icon = ?6, updated_at = CASE
            WHEN name IS NOT ?4 OR icon IS NOT ?6 THEN ?7 ELSE updated_at END
         WHERE {ON_VISIBLE} AND list_id = ?2 AND id = ?3 RETURNING id, name, icon"
    );
    let CategoryValues { name, icon } = values;
    let changed = (user, list, id, name, name_key(name), icon, now);
    let updated = connection.query_row(&update, changed, Category::read);
    found(unique(updated.optional(), &texts::CATEGORY_EXISTS)?)
}

/// Its items stay without a category.
pub(crate) fn delete_category(
    connection: &Connection,
    user: &str,
    list: i64,
    id: i64,
    now: i64,
) -> Result<(), BoxError> {
    let delete = format!(
        "UPDATE categories SET deleted_at = ?4 WHERE {ON_VISIBLE} AND list_id = ?2 AND id = ?3"
    );
    if connection.execute(&delete, (user, list, id, now))? == 0 {
        return Err(GroceryError::NotFound.into());
    }
    let clear = "UPDATE items SET category_id = NULL, updated_at = ?2 WHERE category_id = ?1";
    connection.execute(clear, (id, now))?;
    Ok(())
}

/// The IDs have to be the ones of all categories of the list, each of them once.
pub(crate) fn order_categories(
    connection: &Connection,
    user: &str,
    list: i64,
    ids: &[i64],
    now: i64,
) -> Result<Page<Category>, BoxError> {
    let page = PageRequest {
        offset: 0,
        limit: MAX_CATEGORIES as u32,
    };
    let old = categories(connection, user, list, page)?;
    let mut old: Vec<_> = old.items.iter().map(|category| category.id).collect();
    let mut new = ids.to_vec();
    old.sort_unstable();
    new.sort_unstable();
    if old != new {
        return Err(GroceryError::Invalid(vec![&texts::INVALID_CATEGORY_ORDER]).into());
    }
    let mut update = connection.prepare_cached(
        "UPDATE categories SET position = ?2, updated_at = ?3 WHERE id = ?1 AND position <> ?2",
    )?;
    for (position, id) in ids.iter().enumerate() {
        update.execute((id, position as i64, now))?;
    }
    categories(connection, user, list, page)
}

/// Fails if a category is given that is not on the list.
pub(crate) fn check_category(
    connection: &Connection,
    list: i64,
    category: Option<i64>,
) -> Result<(), BoxError> {
    let select = "SELECT 1 FROM categories WHERE id = ?1 AND list_id = ?2 AND deleted_at IS NULL";
    if let Some(category) = category
        && !connection
            .prepare_cached(select)?
            .exists((category, list))?
    {
        return Err(GroceryError::Unknown(&texts::UNKNOWN_CATEGORY).into());
    }
    Ok(())
}
