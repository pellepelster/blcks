//! The grocery lists (GROCERY-1). They are only stored on this node, and not replicated.
//!
//! A user is known by the name of the principal, e.g. the email address. All methods check what the user
//! sees and can change (LIST-2).

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

mod changes;
mod store;
#[cfg(test)]
mod tests;
pub mod texts;
mod values;

use std::io;
use std::sync::Arc;
use std::time::{SystemTime, UNIX_EPOCH};

use async_trait::async_trait;
use blcks_core::storage::run_blocking;
use blcks_database_sqlite::EncryptedDatabase;
use blcks_encryption::envelope::StorageKey;
use blcks_module::{
    BoxError, ControllerDataDirectory, EnabledSetting, Health, HealthStatus, Module, ModuleId,
    ModuleType, SettingsSource,
};
use rusqlite::{Connection, Transaction};
use schemars::{JsonSchema, Schema, SchemaGenerator};
use serde::Serialize;

pub use self::changes::ListChanges;
use self::changes::Notifier;
pub use self::store::{Category, Item, List, Suggestion, Time};
use self::texts::{Language, Text};
pub use self::values::{CategoryValues, ItemValues, ListValues, NewItem};

static ENABLED: EnabledSetting = EnabledSetting::new(
    "Use the grocery lists",
    "While this is off, nobody can read or change the lists. They are kept.",
    true,
);

/// The name of the database.
const DATABASE: &str = "grocery";

pub const DEFAULT_LIMIT: u32 = 50;
pub const MAX_LIMIT: u32 = 100;

/// Which part of a list is requested.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct PageRequest {
    pub offset: i64,
    pub limit: u32,
}

impl Default for PageRequest {
    fn default() -> Self {
        Self {
            offset: 0,
            limit: DEFAULT_LIMIT,
        }
    }
}

impl PageRequest {
    fn of<T>(self, items: Vec<T>, total: i64) -> Page<T> {
        let Self { offset, limit } = self;
        let pagination = Pagination {
            offset,
            limit,
            total,
        };
        Page { items, pagination }
    }
}

#[derive(Clone, Debug, PartialEq, Serialize, JsonSchema)]
#[schemars(rename = "{T}Page")]
pub struct Page<T> {
    pub items: Vec<T>,
    pub pagination: Pagination,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, JsonSchema)]
#[schemars(rename = "PaginationResponse")]
pub struct Pagination {
    pub offset: i64,
    pub limit: u32,
    /// Of all pages together.
    pub total: i64,
}

#[derive(Debug, thiserror::Error)]
pub enum GroceryError {
    /// Also if it exists, but the user does not see it, or can not do this.
    #[error("it does not exist")]
    NotFound,
    /// Everything that is wrong with the values.
    #[error("the values are not valid: {0:?}")]
    Invalid(Vec<&'static Text>),
    /// The name is already used.
    #[error("the name is already used")]
    Exists(&'static Text),
    /// Only the owner can do this (LIST-2).
    #[error("only the owner can do this")]
    NotOwner,
    /// The values name something else that the user does not see.
    #[error("the values name something that does not exist")]
    Unknown(&'static Text),
    #[error(transparent)]
    Failed(io::Error),
}

/// All that the module stores.
pub struct GroceryStorage {
    database: EncryptedDatabase,
}

impl GroceryStorage {
    /// Creates it if it is missing. The first key is used for new files, all others only to open existing
    /// ones.
    pub fn open(
        directory: &ControllerDataDirectory,
        keys: &[StorageKey],
    ) -> Result<Self, BoxError> {
        let path = directory.database(GroceryModule::TYPE, ModuleId::DEFAULT, DATABASE);
        Ok(Self {
            database: EncryptedDatabase::open(&path, keys, store::MIGRATIONS)?,
        })
    }

    pub fn exists(directory: &ControllerDataDirectory) -> io::Result<bool> {
        let path = directory.database(GroceryModule::TYPE, ModuleId::DEFAULT, DATABASE);
        EncryptedDatabase::exists(&path)
    }

    /// Uses the first key from now on, the others are only used to open what is there. It can be
    /// repeated.
    pub fn change_storage_key(&self, keys: &[StorageKey]) -> io::Result<()> {
        self.database.change_key(keys)
    }
}

type Clock = Box<dyn Fn() -> i64 + Send + Sync>;

pub struct GroceryModule {
    storage: Arc<GroceryStorage>,
    settings: Box<dyn SettingsSource>,
    notifier: Notifier,
    /// Milliseconds since 1970.
    clock: Clock,
}

#[derive(Serialize, JsonSchema)]
struct GroceryDetails {
    /// How many lists all users have together, null if this is not known.
    lists: Option<u64>,
    /// Why the lists can not be read.
    error: Option<String>,
}

impl GroceryModule {
    pub const TYPE: ModuleType = ModuleType::new("grocery");
    pub const ENABLED: &'static EnabledSetting = &ENABLED;

    /// The settings have to be the ones of this module.
    pub fn new(storage: GroceryStorage, settings: impl SettingsSource) -> Self {
        let now = || {
            let now = SystemTime::now().duration_since(UNIX_EPOCH);
            now.map_or(0, |now| now.as_millis() as i64)
        };
        Self::with_clock(storage, settings, Box::new(now))
    }

    fn with_clock(storage: GroceryStorage, settings: impl SettingsSource, clock: Clock) -> Self {
        Self {
            storage: Arc::new(storage),
            settings: Box::new(settings),
            notifier: Notifier::default(),
            clock,
        }
    }

    /// The lists that the user sees. The first time, a list is made for them (LIST-1).
    pub async fn lists(
        &self,
        user: &str,
        language: Language,
        page: PageRequest,
    ) -> Result<Page<List>, GroceryError> {
        let name = user.to_string();
        let had_list = self.read(move |c| store::had_list(c, &name)).await?;
        let (name, now) = (user.to_string(), (self.clock)());
        if !had_list {
            let first = self.write(move |t| {
                // Could have been made by another request in the meantime.
                if store::had_list(t, &name)? {
                    return Ok(None);
                }
                let values = ListValues {
                    name: texts::first_list(language).to_string(),
                    ..ListValues::default()
                };
                store::insert_list(t, &name, &values, language, now).map(Some)
            });
            if let Some(first) = first.await? {
                self.notifier.changed(first.id);
            }
        }
        let user = user.to_string();
        self.read(move |c| store::lists(c, &user, page)).await
    }

    pub async fn list(&self, user: &str, id: i64) -> Result<List, GroceryError> {
        let user = user.to_string();
        self.read(move |c| store::list(c, &user, id)).await
    }

    /// The names of the default categories are in the language.
    pub async fn add_list(
        &self,
        user: &str,
        values: ListValues,
        language: Language,
    ) -> Result<List, GroceryError> {
        let (user, values, now) = (user.to_string(), values.check()?, (self.clock)());
        let insert = self.write(move |t| store::insert_list(t, &user, &values, language, now));
        let list = insert.await?;
        self.notifier.changed(list.id);
        Ok(list)
    }

    pub async fn change_list(
        &self,
        user: &str,
        id: i64,
        values: ListValues,
    ) -> Result<List, GroceryError> {
        let (user, values, now) = (user.to_string(), values.check()?, (self.clock)());
        let update = self.write(move |t| store::update_list(t, &user, id, &values, now));
        let (list, was_unshared) = update.await?;
        if was_unshared {
            self.notifier.unshared(id);
        } else {
            self.notifier.changed(id);
        }
        Ok(list)
    }

    pub async fn delete_list(&self, user: &str, id: i64) -> Result<(), GroceryError> {
        let (user, now) = (user.to_string(), (self.clock)());
        let delete = self.write(move |t| store::delete_list(t, &user, id, now));
        delete.await?;
        self.notifier.changed(id);
        Ok(())
    }

    /// What is to buy, and with `checked` also what was bought before (GROCERY-2).
    pub async fn items(
        &self,
        user: &str,
        list: i64,
        checked: bool,
        page: PageRequest,
    ) -> Result<Page<Item>, GroceryError> {
        let user = user.to_string();
        let read = self.read(move |c| store::items(c, &user, list, checked, page));
        read.await
    }

    pub async fn item(&self, user: &str, id: i64) -> Result<Item, GroceryError> {
        let user = user.to_string();
        self.read(move |c| store::item(c, &user, id)).await
    }

    pub async fn add_item(&self, user: &str, item: NewItem) -> Result<Item, GroceryError> {
        let (list, values) = item.values();
        let (user, values, now) = (user.to_string(), values.check()?, (self.clock)());
        self.write_item(move |t| store::insert_item(t, &user, list, &values, now))
            .await
    }

    pub async fn change_item(
        &self,
        user: &str,
        id: i64,
        values: ItemValues,
    ) -> Result<Item, GroceryError> {
        let (user, values, now) = (user.to_string(), values.check()?, (self.clock)());
        self.write_item(move |t| store::update_item(t, &user, id, &values, now))
            .await
    }

    /// `None` removes the category of the item.
    pub async fn set_category(
        &self,
        user: &str,
        id: i64,
        category: Option<i64>,
    ) -> Result<Item, GroceryError> {
        let (user, now) = (user.to_string(), (self.clock)());
        self.write_item(move |t| store::set_category(t, &user, id, category, now))
            .await
    }

    /// The item was bought (GROCERY-2).
    pub async fn check_item(&self, user: &str, id: i64) -> Result<Item, GroceryError> {
        let (user, now) = (user.to_string(), (self.clock)());
        self.write_item(move |t| store::check_item(t, &user, id, now))
            .await
    }

    pub async fn delete_item(&self, user: &str, id: i64) -> Result<(), GroceryError> {
        let (user, now) = (user.to_string(), (self.clock)());
        let delete = self.write(move |t| store::delete_item(t, &user, id, now));
        self.notifier.changed(delete.await?);
        Ok(())
    }

    /// Names of earlier items that contain the text (GROCERY-3).
    pub async fn suggestions(
        &self,
        user: &str,
        list: i64,
        text: &str,
        page: PageRequest,
    ) -> Result<Page<Suggestion>, GroceryError> {
        let (user, text) = (user.to_string(), text.to_string());
        let read = self.read(move |c| store::suggestions(c, &user, list, &text, page));
        read.await
    }

    /// Removes a suggestion, and all bought items with its name (GROCERY-3).
    pub async fn forget(&self, user: &str, list: i64, id: i64) -> Result<(), GroceryError> {
        let (user, now) = (user.to_string(), (self.clock)());
        let forget = self.write(move |t| store::forget(t, &user, list, id, now));
        self.write_to(list, forget).await
    }

    pub async fn categories(
        &self,
        user: &str,
        list: i64,
        page: PageRequest,
    ) -> Result<Page<Category>, GroceryError> {
        let user = user.to_string();
        let read = self.read(move |c| store::categories(c, &user, list, page));
        read.await
    }

    pub async fn add_category(
        &self,
        user: &str,
        list: i64,
        values: CategoryValues,
    ) -> Result<Category, GroceryError> {
        let (user, values, now) = (user.to_string(), values.check()?, (self.clock)());
        let insert = self.write(move |t| store::insert_category(t, &user, list, &values, now));
        self.write_to(list, insert).await
    }

    pub async fn change_category(
        &self,
        user: &str,
        list: i64,
        id: i64,
        values: CategoryValues,
    ) -> Result<Category, GroceryError> {
        let (user, values, now) = (user.to_string(), values.check()?, (self.clock)());
        let update = self.write(move |t| store::update_category(t, &user, list, id, &values, now));
        self.write_to(list, update).await
    }

    pub async fn delete_category(
        &self,
        user: &str,
        list: i64,
        id: i64,
    ) -> Result<(), GroceryError> {
        let (user, now) = (user.to_string(), (self.clock)());
        let delete = self.write(move |t| store::delete_category(t, &user, list, id, now));
        self.write_to(list, delete).await
    }

    /// Needs the IDs of all categories of the list in their new order.
    pub async fn order_categories(
        &self,
        user: &str,
        list: i64,
        ids: Vec<i64>,
    ) -> Result<Page<Category>, GroceryError> {
        let (user, now) = (user.to_string(), (self.clock)());
        let order = self.write(move |t| store::order_categories(t, &user, list, &ids, now));
        self.write_to(list, order).await
    }

    /// Tells which lists that the user sees change from now on (LIST-3).
    pub fn changes(self: &Arc<Self>, user: &str) -> ListChanges {
        ListChanges::new(self.clone(), user)
    }

    async fn sees_changes(&self, user: &str, list: i64) -> Result<bool, GroceryError> {
        let user = user.to_string();
        let read = self.read(move |c| store::sees_changes(c, &user, list));
        read.await
    }

    /// Reports the change of the list of the item (LIST-3).
    async fn write_item(
        &self,
        action: impl FnOnce(&Transaction) -> Result<Item, BoxError> + Send + 'static,
    ) -> Result<Item, GroceryError> {
        let item = self.write(action).await?;
        self.notifier.changed(item.list_id);
        Ok(item)
    }

    /// Reports the change of the list (LIST-3).
    async fn write_to<T>(
        &self,
        list: i64,
        change: impl Future<Output = Result<T, GroceryError>>,
    ) -> Result<T, GroceryError> {
        let result = change.await?;
        self.notifier.changed(list);
        Ok(result)
    }

    async fn read<T: Send + 'static>(
        &self,
        action: impl FnOnce(&Connection) -> Result<T, BoxError> + Send + 'static,
    ) -> Result<T, GroceryError> {
        let storage = self.storage.clone();
        run(move || storage.database.read(action)).await
    }

    /// Changes everything or, in case of an error, nothing.
    async fn write<T: Send + 'static>(
        &self,
        action: impl FnOnce(&Transaction) -> Result<T, BoxError> + Send + 'static,
    ) -> Result<T, GroceryError> {
        let storage = self.storage.clone();
        run(move || storage.database.write(action)).await
    }
}

async fn run<T: Send + 'static>(
    action: impl FnOnce() -> Result<T, BoxError> + Send + 'static,
) -> Result<T, GroceryError> {
    let result = run_blocking(move || Ok(action())).await;
    result
        .map_err(GroceryError::Failed)?
        .map_err(|error| match error.downcast::<GroceryError>() {
            Ok(error) => *error,
            Err(error) => GroceryError::Failed(io::Error::other(error)),
        })
}

#[async_trait]
impl Module for GroceryModule {
    fn module_type(&self) -> ModuleType {
        Self::TYPE
    }

    fn name(&self) -> &'static str {
        "Grocery"
    }

    /// Never tells names (MODULE-4).
    async fn health(&self) -> Health {
        let (status, lists, error) = match self.read(store::count_lists).await {
            Ok(lists) => (HealthStatus::Healthy, Some(lists), None),
            Err(error) => {
                let error = format!("the lists can not be read: {error}");
                (HealthStatus::Unavailable, None, Some(error))
            }
        };
        Health::new(status, GroceryDetails { lists, error })
    }

    fn details_schema(&self, generator: &mut SchemaGenerator) -> Schema {
        generator.subschema_for::<GroceryDetails>()
    }

    fn enabled_setting(&self) -> Option<&'static EnabledSetting> {
        Some(&ENABLED)
    }

    fn settings_source(&self) -> Option<&dyn SettingsSource> {
        Some(&*self.settings)
    }
}
