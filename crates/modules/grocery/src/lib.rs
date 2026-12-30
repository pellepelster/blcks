//! The grocery lists (GROCERY-1). They are only stored on this node, and not replicated.
//!
//! A user is known by the name of the principal, e.g. the email address. All methods check what the user
//! sees and can change (LIST-2).

// Tests can use files directly (DATA-3).
#![cfg_attr(test, allow(clippy::disallowed_methods, clippy::disallowed_types))]

mod api;
mod changes;
mod constants;
mod discovery;
mod error;
mod images;
mod ingredients;
mod model;
mod photos;
mod settings;
mod storage;
mod store;
#[cfg(feature = "testing")]
pub mod testing;
#[cfg(test)]
mod tests;
mod texts;
mod values;

use std::collections::{HashMap, HashSet};
use std::io;
use std::sync::{Arc, Mutex};

use async_trait::async_trait;
use blcks_authentication::{UserDirectory, parse_address};
use blcks_base::{Page, PageRequest, time_since_1970};
use blcks_core::storage::run_blocking;
use blcks_endpoint::Endpoint;
use blcks_module::{
    BoxError, ConfigurationSource, EnabledSetting, Health, HealthStatus, Module, ModuleSettings,
    ModuleType, Progress, UserSettingsSource,
};
use rusqlite::{Connection, Transaction};
use schemars::{Schema, SchemaGenerator};
use tokio::io::AsyncRead;
use tokio::time::sleep;

use self::changes::{ListChanges, Notifier};
use self::constants::{
    CLEAN_UP_INTERVAL, KEEP_LISTS, KEEP_UNUSED_PHOTOS, MIN_FREE_SPACE_FOR_LISTS,
};
use self::discovery::Limit;
pub use self::discovery::Recognizer;
use self::error::GroceryError;
use self::model::{
    Category, DiscoveredItem, GroceryDetails, Item, List, Photo, StoredPhoto, Suggestion,
};
use self::photos::PhotoContent;
use self::settings::{AI, ENABLED, USER_SETTINGS};
pub use self::storage::GroceryStorage;
use self::texts::Language;
use self::values::{CategoryValues, ItemValues, ListValues, NewItem};

type Clock = Box<dyn Fn() -> i64 + Send + Sync>;

pub struct GroceryModule {
    storage: Arc<GroceryStorage>,
    settings: Box<dyn ConfigurationSource>,
    recognizer: Arc<dyn Recognizer>,
    discoveries: Limit,
    users: Arc<dyn UserDirectory>,
    user_settings: Box<dyn UserSettingsSource>,
    /// Who is a user of the cluster, as it is stored (LIST-4). Forgotten when the lists are cleaned up.
    noticed: Mutex<HashMap<String, bool>>,
    /// Who was missing when the lists were cleaned up the last time. Empty after a restart, when this node
    /// possibly does not know yet that somebody was added again.
    missing: Mutex<HashSet<String>>,
    notifier: Notifier,
    min_free_space: u64,
    /// Milliseconds since 1970.
    clock: Clock,
}

impl GroceryModule {
    pub const TYPE: ModuleType = ModuleType::new("grocery");
    pub const ENABLED: &'static EnabledSetting = &ENABLED;

    /// The settings have to be the ones of this module.
    pub fn new(
        storage: GroceryStorage,
        settings: impl ConfigurationSource,
        recognizer: Arc<dyn Recognizer>,
        users: Arc<dyn UserDirectory>,
        user_settings: impl UserSettingsSource,
    ) -> Self {
        let now = || time_since_1970().as_millis() as i64;
        Self::with_clock(
            storage,
            settings,
            recognizer,
            users,
            user_settings,
            Box::new(now),
        )
    }

    fn with_clock(
        storage: GroceryStorage,
        settings: impl ConfigurationSource,
        recognizer: Arc<dyn Recognizer>,
        users: Arc<dyn UserDirectory>,
        user_settings: impl UserSettingsSource,
        clock: Clock,
    ) -> Self {
        Self {
            storage: Arc::new(storage),
            settings: Box::new(settings),
            recognizer,
            discoveries: Limit::default(),
            users,
            user_settings: Box::new(user_settings),
            noticed: Mutex::default(),
            missing: Mutex::default(),
            notifier: Notifier::default(),
            min_free_space: MIN_FREE_SPACE_FOR_LISTS,
            clock,
        }
    }

    /// The lists that the user sees. The first time, a list is made for them (LIST-1).
    pub(crate) async fn lists(
        &self,
        user: &str,
        language: Language,
        page: PageRequest,
    ) -> Result<Page<List>, GroceryError> {
        self.notice(user).await?;
        let name = user.to_string();
        let had_list = self.read(move |c| store::had_list(c, &name)).await?;
        let (name, now) = (user.to_string(), (self.clock)());
        if !had_list {
            // Does not check the free space, so that the user can always read their lists.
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

    pub(crate) async fn list(&self, user: &str, id: i64) -> Result<List, GroceryError> {
        let user = user.to_string();
        self.read(move |c| store::list(c, &user, id)).await
    }

    /// The names of the default categories are in the language.
    pub(crate) async fn add_list(
        &self,
        user: &str,
        values: ListValues,
        language: Language,
    ) -> Result<List, GroceryError> {
        self.check_space()?;
        self.notice(user).await?;
        let (user, values, now) = (user.to_string(), values.check()?, (self.clock)());
        let insert = self.write(move |t| store::insert_list(t, &user, &values, language, now));
        let list = insert.await?;
        self.notifier.changed(list.id);
        Ok(list)
    }

    pub(crate) async fn change_list(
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

    pub(crate) async fn delete_list(&self, user: &str, id: i64) -> Result<(), GroceryError> {
        let (user, now) = (user.to_string(), (self.clock)());
        let delete = self.write(move |t| store::delete_list(t, &user, id, now));
        self.write_to(id, delete).await
    }

    /// What is to buy, and with `checked` also what was bought before (GROCERY-2).
    pub(crate) async fn items(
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

    pub(crate) async fn item(&self, user: &str, id: i64) -> Result<Item, GroceryError> {
        let user = user.to_string();
        self.read(move |c| store::item(c, &user, id)).await
    }

    pub(crate) async fn add_item(&self, user: &str, item: NewItem) -> Result<Item, GroceryError> {
        self.check_space()?;
        let (list, values) = item.values();
        let (user, now) = (user.to_string(), (self.clock)());
        let category = values.category_id;
        let values = match values.check() {
            Ok(values) => values,
            Err(error) => {
                let check = move |c: &Connection| store::check_place(c, &user, list, category);
                return Err(self.with_unknown(error, check).await);
            }
        };
        self.write_item(move |t| store::insert_item(t, &user, list, &values, now))
            .await
    }

    pub(crate) async fn change_item(
        &self,
        user: &str,
        id: i64,
        values: ItemValues,
    ) -> Result<Item, GroceryError> {
        let (user, now) = (user.to_string(), (self.clock)());
        let category = values.category_id;
        let values = match values.check() {
            Ok(values) => values,
            Err(error) => {
                let check = move |c: &Connection| {
                    let list = store::item(c, &user, id)?.list_id;
                    store::check_category(c, list, category)
                };
                return Err(self.with_unknown(error, check).await);
            }
        };
        self.write_item(move |t| store::update_item(t, &user, id, &values, now))
            .await
    }

    /// Adds what the values name that does not exist to what is wrong with them (API-5).
    async fn with_unknown(
        &self,
        error: GroceryError,
        check: impl FnOnce(&Connection) -> Result<(), BoxError> + Send + 'static,
    ) -> GroceryError {
        let GroceryError::Invalid(mut texts) = error else {
            return error;
        };
        match self.read(check).await {
            Ok(()) => {}
            Err(GroceryError::Unknown(text)) => texts.push(text),
            Err(error) => return error,
        }
        GroceryError::Invalid(texts)
    }

    /// `None` removes the category of the item.
    pub(crate) async fn set_category(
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
    pub(crate) async fn check_item(&self, user: &str, id: i64) -> Result<Item, GroceryError> {
        let (user, now) = (user.to_string(), (self.clock)());
        self.write_item(move |t| store::check_item(t, &user, id, now))
            .await
    }

    pub(crate) async fn delete_item(&self, user: &str, id: i64) -> Result<(), GroceryError> {
        let (user, now) = (user.to_string(), (self.clock)());
        let delete = self.write(move |t| store::delete_item(t, &user, id, now));
        self.notifier.changed(delete.await?);
        Ok(())
    }

    /// Checks and stores a photo. It is deleted if no item gets it (GROCERY-7).
    pub(crate) async fn add_photo(
        &self,
        user: &str,
        content: impl AsyncRead + Send,
    ) -> Result<Photo, GroceryError> {
        self.notice(user).await?;
        let photo = self.storage.photos.add(content).await?;
        let (user, now) = (user.to_string(), (self.clock)());
        self.write(move |t| store::insert_photo(t, &user, &photo, now))
            .await
    }

    /// Only one that the user uploaded. The size is the one that the longer side has at least, if the
    /// photo is that large. Without it, this is the photo itself.
    pub(crate) async fn own_photo(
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
    pub(crate) async fn item_photo(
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
    pub(crate) async fn set_photo(
        &self,
        user: &str,
        id: i64,
        photo: Option<i64>,
    ) -> Result<Item, GroceryError> {
        let (user, now) = (user.to_string(), (self.clock)());
        self.write_item(move |t| store::set_photo(t, &user, id, photo, now))
            .await
    }

    /// Whether an administrator has set up the AI.
    pub(crate) async fn has_ai(&self) -> bool {
        self.recognizer.check().await.is_ok()
    }

    /// Whether the user has turned on the AI for themselves. Never without an account.
    pub(crate) async fn wants_ai(&self, account: Option<&str>) -> Result<bool, GroceryError> {
        let Some(account) = account else {
            return Ok(false);
        };
        let settings = self.user_settings.user_settings(account).await;
        let settings = settings.map_err(|error| GroceryError::Failed(io::Error::other(error)))?;
        Ok(settings.switch(&AI))
    }

    /// The items that an AI finds in a photo that the user uploaded. They are not added to a list
    /// (GROCERY-7).
    pub(crate) async fn discover(
        &self,
        user: &str,
        account: Option<&str>,
        photo: i64,
    ) -> Result<Vec<DiscoveredItem>, GroceryError> {
        let photo = self.stored_photo(user, photo).await?;
        self.recognizer.check().await?;
        if !self.wants_ai(account).await? {
            return Err(GroceryError::NoAi(&texts::AI_OFF_FOR_USER));
        }
        let content = self.storage.photos.read(&photo.object).await?;
        let content = content.ok_or(GroceryError::NotFound)?;
        // Last, so that only photos count that are sent.
        if !self.discoveries.take(user) {
            return Err(GroceryError::TooManyDiscoveries);
        }
        let question = ingredients::question(&content, &photo.content_type);
        let answer = self.recognizer.ask(question).await;
        let ingredients = answer.and_then(|answer| ingredients::parse(&answer));
        Ok(discovery::items(ingredients?))
    }

    /// Makes another user the owner of a shared list whose owner was deleted (LIST-4). Only administrators can
    /// do this, which has to be checked before.
    pub(crate) async fn set_owner(
        &self,
        user: &str,
        id: i64,
        owner: &str,
    ) -> Result<List, GroceryError> {
        let old = self.read(move |c| store::deleted_owner(c, id)).await?;
        // Added again since it was noticed.
        if self.is_user(&old).await? {
            return Err(GroceryError::Exists(&texts::OWNER_EXISTS));
        }
        let new = parse_address(owner).ok_or(GroceryError::Unknown(&texts::UNKNOWN_USER))?;
        if !self.is_user(&new).await? {
            return Err(GroceryError::Unknown(&texts::UNKNOWN_USER));
        }
        self.notice(&new).await?;
        let (user, now) = (user.to_string(), (self.clock)());
        let update = self.write(move |t| store::set_owner(t, &user, id, (&old, &new), now));
        self.write_to(id, update).await
    }

    async fn is_user(&self, name: &str) -> Result<bool, GroceryError> {
        let user = self.users.find(name).await;
        let user = user.map_err(|error| GroceryError::Failed(io::Error::other(error)))?;
        Ok(user.is_some())
    }

    /// Remembers who is a user of the cluster, so that it is noticed when they are deleted (LIST-4). Others who
    /// log in are administrators, whose lists always stay.
    async fn notice(&self, name: &str) -> Result<(), GroceryError> {
        let is_user = self.is_user(name).await?;
        if self.noticed.lock().unwrap().get(name) == Some(&is_user) {
            return Ok(());
        }
        let stored = name.to_string();
        self.write(move |t| store::set_user(t, &stored, is_user))
            .await?;
        self.noticed
            .lock()
            .unwrap()
            .insert(name.to_string(), is_user);
        Ok(())
    }

    /// Deletes the private lists of users who were deleted some time ago (LIST-4). Does nothing if the users can
    /// not be read.
    async fn delete_lists_of_missing(&self) -> Result<(), GroceryError> {
        let mut missing = Vec::new();
        for owner in self.read(store::owners).await? {
            if self.is_user(&owner).await? {
                self.write(move |t| store::set_user(t, &owner, true))
                    .await?;
            } else {
                missing.push(owner);
            }
        }
        // What is stored changes.
        self.noticed.lock().unwrap().clear();
        let last: HashSet<String> = missing.iter().cloned().collect();
        let last = std::mem::replace(&mut *self.missing.lock().unwrap(), last);
        let (now, keep_for) = ((self.clock)(), KEEP_LISTS.as_millis() as i64);
        self.write(move |t| {
            for user in &missing {
                let is_over = store::set_missing(t, user, keep_for, now)?;
                if is_over && last.contains(user) {
                    store::delete_private_lists(t, user, now)?;
                }
            }
            Ok(())
        })
        .await
    }

    /// Deletes lists that nobody has (LIST-4), and photos that no item has (GROCERY-7).
    async fn clean_up(&self) -> Result<(), GroceryError> {
        // The photos have nothing to do with this error.
        if let Err(error) = self.delete_lists_of_missing().await {
            eprintln!("could not delete the lists of deleted users: {error}");
        }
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
    pub(crate) async fn suggestions(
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
    pub(crate) async fn forget(&self, user: &str, list: i64, id: i64) -> Result<(), GroceryError> {
        let (user, now) = (user.to_string(), (self.clock)());
        let forget = self.write(move |t| store::forget(t, &user, list, id, now));
        self.write_to(list, forget).await
    }

    pub(crate) async fn categories(
        &self,
        user: &str,
        list: i64,
        page: PageRequest,
    ) -> Result<Page<Category>, GroceryError> {
        let user = user.to_string();
        let read = self.read(move |c| store::categories(c, &user, list, page));
        read.await
    }

    pub(crate) async fn add_category(
        &self,
        user: &str,
        list: i64,
        values: CategoryValues,
    ) -> Result<Category, GroceryError> {
        self.check_space()?;
        let (user, values, now) = (user.to_string(), values.check()?, (self.clock)());
        let insert = self.write(move |t| store::insert_category(t, &user, list, &values, now));
        self.write_to(list, insert).await
    }

    pub(crate) async fn change_category(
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

    pub(crate) async fn delete_category(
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
    pub(crate) async fn order_categories(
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
    pub(crate) fn changes(self: &Arc<Self>, user: &str) -> ListChanges {
        ListChanges::new(self.clone(), user)
    }

    async fn sees_changes(&self, user: &str, list: i64) -> Result<bool, GroceryError> {
        let user = user.to_string();
        let read = self.read(move |c| store::sees_changes(c, &user, list));
        read.await
    }

    /// Has to be called before something is added.
    fn check_space(&self) -> Result<(), GroceryError> {
        let photos = &self.storage.photos;
        photos.check_space(self.min_free_space, &texts::NO_ROOM_ON_LISTS)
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
                    ..GroceryDetails::default()
                };
                (HealthStatus::Healthy, details)
            }
            Err(error) => {
                let details = GroceryDetails {
                    error: Some(format!("the lists can not be read: {error}")),
                    ..GroceryDetails::default()
                };
                (HealthStatus::Unavailable, details)
            }
        };
        Health::new(status, details)
    }

    fn health_schema(&self, generator: &mut SchemaGenerator) -> Schema {
        generator.subschema_for::<GroceryDetails>()
    }

    fn endpoints(self: Arc<Self>) -> Vec<Endpoint> {
        let mut all = api::lists::endpoints(&self);
        all.extend(api::categories::endpoints(&self));
        all.extend(api::items::endpoints(&self));
        all.extend(api::photos::endpoints(&self));
        all.push(api::changes::endpoint(&self));
        all
    }

    fn user_settings(&self) -> Option<&'static ModuleSettings> {
        Some(&USER_SETTINGS)
    }

    fn enabled_setting(&self) -> Option<&'static EnabledSetting> {
        Some(&ENABLED)
    }

    fn configuration_source(&self) -> Option<&dyn ConfigurationSource> {
        Some(&*self.settings)
    }
}
