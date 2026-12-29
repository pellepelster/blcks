//! The grocery lists (GROCERY-1). They are only stored on this node, and not replicated.
//!
//! A user is known by the name of the principal, e.g. the email address. All methods check what the user
//! sees and can change (LIST-2).

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

mod changes;
mod discovery;
mod images;
mod ingredients;
mod photos;
mod store;
#[cfg(test)]
mod tests;
pub mod texts;
mod values;

use std::io;
use std::sync::Arc;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use async_trait::async_trait;
use blcks_core::storage::run_blocking;
use blcks_database_sqlite::EncryptedDatabase;
use blcks_encryption::envelope::StorageKey;
use blcks_module::{
    BoxError, ControllerDataDirectory, EnabledSetting, Health, HealthStatus, Module, ModuleId,
    ModuleType, Progress, SettingsSource,
};
use blcks_module_openrouter::OpenRouterError;
use blcks_object_data::{ObjectStorage, RotationError, RotationReport};
use rusqlite::{Connection, Transaction};
use schemars::{JsonSchema, Schema, SchemaGenerator};
use serde::Serialize;
use tokio::io::AsyncRead;
use tokio::time::sleep;

pub use self::changes::ListChanges;
use self::changes::Notifier;
use self::discovery::Limit;
pub use self::discovery::{DiscoveredItem, Recognizer};
use self::photos::Photos;
pub use self::photos::{MAX_PHOTO_SIZE, PhotoContent, THUMBNAIL_SIZE};
use self::store::StoredPhoto;
pub use self::store::{Category, Item, List, Photo, Suggestion, Time};
use self::texts::{Language, Text};
pub use self::values::{CategoryValues, ItemValues, ListValues, NewItem};

static ENABLED: EnabledSetting = EnabledSetting::new(
    "Use the grocery lists",
    "While this is off, nobody can read or change the lists. They are kept.",
    true,
);

/// The name of the database.
const DATABASE: &str = "grocery";

/// How long a photo is kept that no item has (GROCERY-7).
const KEEP_UNUSED_PHOTOS: Duration = Duration::from_secs(24 * 60 * 60);
const CLEAN_UP_INTERVAL: Duration = Duration::from_secs(60 * 60);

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
    #[error("the photo is too large")]
    TooLarge,
    /// The disk is almost full.
    #[error("there is no room for more photos")]
    NoRoom,
    /// It works again after a moment.
    #[error("too many copies of photos are made at the same time")]
    Busy,
    /// The AI can not be used.
    #[error("the AI can not be used")]
    NoAi(&'static Text),
    #[error("too many photos of the user were read")]
    TooManyDiscoveries,
    #[error("the items could not be found: {0}")]
    NotDiscovered(OpenRouterError),
    #[error(transparent)]
    Failed(io::Error),
}

/// All that the module stores.
pub struct GroceryStorage {
    database: Arc<EncryptedDatabase>,
    photos: Photos,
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
            database: Arc::new(EncryptedDatabase::open(&path, keys, store::MIGRATIONS)?),
            photos: Photos::open(directory, keys)?,
        })
    }

    /// Has to be called before it is used.
    pub async fn start(&self, progress: Progress) -> Result<(), BoxError> {
        self.photos.objects.start(progress).await
    }

    pub fn exists(directory: &ControllerDataDirectory) -> io::Result<bool> {
        let path = directory.database(GroceryModule::TYPE, ModuleId::DEFAULT, DATABASE);
        EncryptedDatabase::exists(&path)
    }

    /// Uses the new key from now on. It can be repeated. If only some photos are damaged, everything else
    /// is changed.
    pub async fn change_storage_key(
        &self,
        old: &StorageKey,
        new: &StorageKey,
        progress: Progress,
    ) -> Result<RotationReport, RotationError> {
        let result = self.photos.objects.rotate_storage_key(new, progress).await;
        if matches!(result, Err(RotationError::Interrupted(_))) {
            return result;
        }
        let (database, keys) = (self.database.clone(), [new.clone(), old.clone()]);
        let change = run_blocking(move || Ok(database.change_key(&keys)?));
        change.await.map_err(RotationError::Interrupted)?;
        result
    }
}

type Clock = Box<dyn Fn() -> i64 + Send + Sync>;

pub struct GroceryModule {
    storage: Arc<GroceryStorage>,
    settings: Box<dyn SettingsSource>,
    recognizer: Arc<dyn Recognizer>,
    discoveries: Limit,
    notifier: Notifier,
    /// Milliseconds since 1970.
    clock: Clock,
}

#[derive(Serialize, JsonSchema)]
struct GroceryDetails {
    /// How many lists all users have together, null if this is not known.
    lists: Option<u64>,
    /// How many photos are stored, null if this is not known.
    photos: Option<u64>,
    /// Why the lists can not be read.
    error: Option<String>,
}

impl GroceryModule {
    pub const TYPE: ModuleType = ModuleType::new("grocery");
    pub const ENABLED: &'static EnabledSetting = &ENABLED;

    /// The settings have to be the ones of this module.
    pub fn new(
        storage: GroceryStorage,
        settings: impl SettingsSource,
        recognizer: Arc<dyn Recognizer>,
    ) -> Self {
        let now = || {
            let now = SystemTime::now().duration_since(UNIX_EPOCH);
            now.map_or(0, |now| now.as_millis() as i64)
        };
        Self::with_clock(storage, settings, recognizer, Box::new(now))
    }

    fn with_clock(
        storage: GroceryStorage,
        settings: impl SettingsSource,
        recognizer: Arc<dyn Recognizer>,
        clock: Clock,
    ) -> Self {
        Self {
            storage: Arc::new(storage),
            settings: Box::new(settings),
            recognizer,
            discoveries: Limit::default(),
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

    /// Checks and stores a photo. It is deleted if no item gets it (GROCERY-7).
    pub async fn add_photo(
        &self,
        user: &str,
        content: impl AsyncRead + Send,
    ) -> Result<Photo, GroceryError> {
        let photo = self.storage.photos.add(content).await?;
        let (user, now) = (user.to_string(), (self.clock)());
        self.write(move |t| store::insert_photo(t, &user, &photo, now))
            .await
    }

    /// Only one that the user uploaded. The size is the one that the longer side has at least, if the
    /// photo is that large. Without it, this is the photo itself.
    pub async fn own_photo(
        &self,
        user: &str,
        id: i64,
        size: Option<u32>,
    ) -> Result<PhotoContent, GroceryError> {
        let photo = self.stored_photo(user, id).await?;
        self.storage.photos.content(photo, size).await
    }

    async fn stored_photo(&self, user: &str, id: i64) -> Result<StoredPhoto, GroceryError> {
        let user = user.to_string();
        self.read(move |c| store::own_photo(c, &user, id)).await
    }

    /// The photo of an item (GROCERY-4), with the same sizes.
    pub async fn item_photo(
        &self,
        user: &str,
        item: i64,
        id: i64,
        size: Option<u32>,
    ) -> Result<PhotoContent, GroceryError> {
        let user = user.to_string();
        let read = self.read(move |c| store::item_photo(c, &user, item, id));
        self.storage.photos.content(read.await?, size).await
    }

    /// `None` removes the photo of the item.
    pub async fn set_photo(
        &self,
        user: &str,
        id: i64,
        photo: Option<i64>,
    ) -> Result<Item, GroceryError> {
        let (user, now) = (user.to_string(), (self.clock)());
        self.write_item(move |t| store::set_photo(t, &user, id, photo, now))
            .await
    }

    /// Whether `discover` can be used now.
    pub async fn can_discover(&self) -> bool {
        self.recognizer.check().await.is_ok()
    }

    /// The items that an AI finds in a photo that the user uploaded. They are not added to a list
    /// (GROCERY-7).
    pub async fn discover(
        &self,
        user: &str,
        photo: i64,
    ) -> Result<Vec<DiscoveredItem>, GroceryError> {
        let photo = self.stored_photo(user, photo).await?;
        self.recognizer.check().await.map_err(not_discovered)?;
        let content = self.storage.photos.read(&photo.object).await?;
        let content = content.ok_or(GroceryError::NotFound)?;
        // Last, so that only photos count that are sent.
        if !self.discoveries.take(user) {
            return Err(GroceryError::TooManyDiscoveries);
        }
        let question = ingredients::question(&content, &photo.content_type);
        let answer = self.recognizer.ask(question).await;
        let ingredients = answer.and_then(|answer| ingredients::parse(&answer));
        Ok(discovery::items(ingredients.map_err(not_discovered)?))
    }

    /// Deletes photos that no item has (GROCERY-7).
    async fn clean_up(&self) -> Result<(), GroceryError> {
        let (now, keep_for) = ((self.clock)(), KEEP_UNUSED_PHOTOS.as_millis() as i64);
        let delete = self.write(move |t| store::delete_unused_photos(t, keep_for, now));
        let photos = &self.storage.photos;
        for object in delete.await? {
            photos.delete(&object).await?;
        }
        let known = self.read(store::photo_objects).await?;
        let unknown = photos.delete_unknown(|object| known.contains(object), now - keep_for);
        unknown.await.map_err(GroceryError::Failed)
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

fn not_discovered(error: OpenRouterError) -> GroceryError {
    match error {
        OpenRouterError::Off => GroceryError::NoAi(&texts::AI_OFF),
        OpenRouterError::NoKey => GroceryError::NoAi(&texts::NO_API_KEY),
        error => GroceryError::NotDiscovered(error),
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

    async fn pre_start(&self, progress: Progress) -> Result<(), BoxError> {
        self.storage.start(progress).await
    }

    async fn start(self: Arc<Self>) -> Result<(), BoxError> {
        loop {
            // MODULE-8
            if self.settings.is_on().await.unwrap_or(false)
                && let Err(error) = self.clean_up().await
            {
                eprintln!("could not delete old photos: {error}");
            }
            sleep(CLEAN_UP_INTERVAL).await;
        }
    }

    /// Never tells names (MODULE-4).
    async fn health(&self) -> Health {
        let count = |c: &Connection| Ok((store::count_lists(c)?, store::count_photos(c)?));
        let (status, details) = match self.read(count).await {
            Ok((lists, photos)) => {
                let details = GroceryDetails {
                    lists: Some(lists),
                    photos: Some(photos),
                    error: None,
                };
                (HealthStatus::Healthy, details)
            }
            Err(error) => {
                let details = GroceryDetails {
                    lists: None,
                    photos: None,
                    error: Some(format!("the lists can not be read: {error}")),
                };
                (HealthStatus::Unavailable, details)
            }
        };
        Health::new(status, details)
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
