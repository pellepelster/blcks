use std::sync::Mutex;
use std::sync::atomic::{AtomicBool, AtomicI64, AtomicUsize, Ordering};
use std::task::{Context, Waker};
use std::time::Duration;

use blcks_authentication::KnownUser;
use blcks_encryption::Secret;
use blcks_module_openrouter::Question;
use blcks_settings::{Settings, accept};
use image::ImageFormat;
use serde_json::json;
use tempfile::TempDir;
use tokio::io::AsyncReadExt;
use tokio::time::timeout;

use super::*;
use crate::images::tests::{has_secret, image, with_camera_data};
use crate::texts::{
    AI_OFF_FOR_USER, CATEGORY_EXISTS, INVALID_CATEGORY_ORDER, LIST_EXISTS, NO_ROOM,
    NO_ROOM_ON_LISTS, NOT_A_PHOTO, OWNER_EXISTS, OWNER_HAS_LIST, TOO_MANY_CATEGORIES,
    TOO_MANY_ITEMS, TOO_MANY_LISTS, UNKNOWN_CATEGORY, UNKNOWN_LIST, UNKNOWN_USER,
};

const ANNA: &str = "anna@example.org";
const BEN: &str = "ben@example.org";
const ALL: PageRequest = PageRequest {
    offset: 0,
    limit: MAX_LIMIT,
};

struct NoSettings;

#[async_trait]
impl SettingsSource for NoSettings {
    async fn settings(&self) -> Result<Option<Settings>, BoxError> {
        Ok(Some(Settings::default()))
    }
}

/// Only Anna and Ben have turned on the AI.
struct WithAi;

#[async_trait]
impl UserSettingsSource for WithAi {
    async fn user_settings(&self, account: &str) -> Result<Settings, BoxError> {
        if account == "damaged" {
            return Err("not readable".into());
        }
        let is_on = [ANNA, BEN].contains(&account);
        let on = json!({ "ai": is_on });
        Ok(Settings::default().with(&accept(&[&AI], on.as_object().unwrap()).0))
    }
}

/// The addresses of the users, or an error. All others are administrators.
struct TestUsers(Mutex<Option<Vec<&'static str>>>);

impl Default for TestUsers {
    fn default() -> Self {
        Self(Mutex::new(Some(vec![ANNA, BEN])))
    }
}

#[async_trait]
impl UserDirectory for TestUsers {
    async fn find(&self, address: &str) -> Result<Option<KnownUser>, BoxError> {
        let users = self.0.lock().unwrap();
        let is_user = users.as_ref().ok_or("not readable")?.contains(&address);
        Ok(is_user.then(|| KnownUser {
            id: address.to_string(),
            sessions: String::new(),
        }))
    }
}

/// Tells whether the module is on.
struct Switch(Arc<AtomicBool>);

#[async_trait]
impl SettingsSource for Switch {
    async fn settings(&self) -> Result<Option<Settings>, BoxError> {
        let is_on = self.0.load(Ordering::Relaxed);
        Ok(is_on.then(Settings::default))
    }
}

/// Finds an item with the size of the photo, unless there is an error.
#[derive(Default)]
struct TestAi {
    error: Mutex<Option<OpenRouterError>>,
    /// Only when it is asked, as if it was not known before.
    fails: AtomicBool,
    asked: AtomicUsize,
}

#[async_trait]
impl Recognizer for TestAi {
    async fn check(&self) -> Result<(), OpenRouterError> {
        self.error.lock().unwrap().clone().map_or(Ok(()), Err)
    }

    async fn ask(&self, question: Question<'_>) -> Result<String, OpenRouterError> {
        assert!(question.prompt.contains("recipe") && question.schema.is_some());
        self.asked.fetch_add(1, Ordering::Relaxed);
        if self.fails.load(Ordering::Relaxed) {
            return Err(OpenRouterError::NotReachable);
        }
        let found = json!({ "name": question.content_type, "quantity": question.image.len() });
        Ok(json!({ "ingredients": [found] }).to_string())
    }
}

fn key(secret: &str) -> StorageKey {
    StorageKey::derive(&Secret::new(secret.repeat(2)).unwrap())
}

fn storage(directory: &TempDir, keys: &[StorageKey]) -> Result<GroceryStorage, BoxError> {
    GroceryStorage::open(&ControllerDataDirectory::new(directory.path()), keys)
}

/// One second passes between two changes.
fn open(directory: &TempDir) -> Arc<GroceryModule> {
    let storage = storage(directory, &[key("0123456789abcdef")]).unwrap();
    open_at(storage, Arc::new(AtomicI64::new(1_793_260_800_000)))
}

fn open_at(storage: GroceryStorage, last: Arc<AtomicI64>) -> Arc<GroceryModule> {
    open_with(storage, last, Arc::default())
}

fn open_with(
    storage: GroceryStorage,
    last: Arc<AtomicI64>,
    users: Arc<TestUsers>,
) -> Arc<GroceryModule> {
    let clock = Box::new(move || last.fetch_add(1000, Ordering::Relaxed));
    Arc::new(GroceryModule::with_clock(
        storage,
        NoSettings,
        Arc::new(TestAi::default()),
        users,
        WithAi,
        clock,
    ))
}

async fn start(module: &GroceryModule) {
    let (progress, _steps) = Progress::new();
    module.pre_start(progress).await.unwrap();
}

struct Test {
    module: Arc<GroceryModule>,
    users: Arc<TestUsers>,
    now: Arc<AtomicI64>,
    _directory: TempDir,
}

impl Test {
    fn new() -> Self {
        let directory = TempDir::new().unwrap();
        let storage = storage(&directory, &[key("0123456789abcdef")]).unwrap();
        let now = Arc::new(AtomicI64::new(1_793_260_800_000));
        let users = Arc::new(TestUsers::default());
        Self {
            module: open_with(storage, now.clone(), users.clone()),
            users,
            now,
            _directory: directory,
        }
    }

    /// The time passes until the next change.
    fn pass(&self, milliseconds: i64) {
        self.now.fetch_add(milliseconds, Ordering::Relaxed);
    }

    async fn add_photo(&self, user: &str) -> i64 {
        start(&self.module).await;
        let content = image(600, 300, ImageFormat::Jpeg);
        let photo = self.module.add_photo(user, content.as_slice()).await;
        photo.unwrap().id
    }

    /// How many photos and copies are stored.
    async fn objects(&self) -> usize {
        let objects = self
            .module
            .storage
            .photos
            .objects
            .list_objects("", None, 1000);
        objects.await.unwrap().objects.len()
    }

    async fn add_list(&self, user: &str, name: &str, shared: bool) -> i64 {
        let values = list_values(name, shared);
        let list = self.module.add_list(user, values, Language::English).await;
        list.unwrap().id
    }

    async fn lists(&self, user: &str) -> Vec<List> {
        let lists = self.module.lists(user, Language::English, ALL).await;
        lists.unwrap().items
    }

    async fn add(&self, user: &str, list: i64, name: &str) -> i64 {
        self.add_item(user, new_item(list, name)).await.id
    }

    async fn add_item(&self, user: &str, item: NewItem) -> Item {
        self.module.add_item(user, item).await.unwrap()
    }

    async fn buy(&self, user: &str, item: i64) {
        self.module.check_item(user, item).await.unwrap();
    }

    async fn add_bought(&self, user: &str, list: i64, name: &str) -> i64 {
        let id = self.add(user, list, name).await;
        self.buy(user, id).await;
        id
    }

    async fn names(&self, user: &str, list: i64, checked: bool) -> Vec<String> {
        let items = self.module.items(user, list, checked, ALL).await.unwrap();
        items.items.into_iter().map(|item| item.name).collect()
    }

    async fn suggested(&self, user: &str, list: i64, text: &str) -> Vec<String> {
        let found = self.module.suggestions(user, list, text, ALL).await;
        let found = found.unwrap().items.into_iter();
        found.map(|suggestion| suggestion.name).collect()
    }

    async fn categories(&self, user: &str, list: i64) -> Vec<Category> {
        let categories = self.module.categories(user, list, ALL).await;
        categories.unwrap().items
    }

    async fn category(&self, list: i64, name: &str) -> i64 {
        let all = self.categories(ANNA, list).await;
        all.iter().find(|one| one.name == name).unwrap().id
    }

    async fn add_category(&self, user: &str, list: i64, name: &str) -> i64 {
        let values = category_values(name, None);
        let category = self.module.add_category(user, list, values).await;
        category.unwrap().id
    }
}

fn list_values(name: &str, shared: bool) -> ListValues {
    ListValues {
        name: name.to_string(),
        shared,
        icon: None,
    }
}

fn category_values(name: &str, icon: Option<&str>) -> CategoryValues {
    CategoryValues {
        name: name.to_string(),
        icon: icon.map(str::to_string),
    }
}

fn new_item(list_id: i64, name: &str) -> NewItem {
    NewItem {
        list_id,
        name: name.to_string(),
        ..NewItem::default()
    }
}

fn item_values(name: &str) -> ItemValues {
    ItemValues {
        name: name.to_string(),
        ..ItemValues::default()
    }
}

fn is_not_found<T>(result: Result<T, GroceryError>) -> bool {
    matches!(result, Err(GroceryError::NotFound))
}

fn is_not_owner<T>(result: Result<T, GroceryError>) -> bool {
    matches!(result, Err(GroceryError::NotOwner))
}

fn exists<T>(result: Result<T, GroceryError>) -> &'static Text {
    match result {
        Err(GroceryError::Exists(text)) => text,
        _ => panic!("the name was not taken"),
    }
}

fn full<T>(result: Result<T, GroceryError>) -> &'static Text {
    match result {
        Err(GroceryError::Full(text)) => text,
        _ => panic!("there was enough space"),
    }
}

fn unknown<T>(result: Result<T, GroceryError>) -> &'static Text {
    match result {
        Err(GroceryError::Unknown(text)) => text,
        _ => panic!("nothing was unknown"),
    }
}

fn invalid<T>(result: Result<T, GroceryError>) -> Vec<&'static Text> {
    match result {
        Err(GroceryError::Invalid(texts)) => texts,
        _ => panic!("the values were valid"),
    }
}

#[tokio::test]
async fn list_1_a_user_gets_a_first_list_only_once() {
    let test = Test::new();
    // The list of somebody else does not count.
    test.add_list(ANNA, "Party", true).await;
    let mut changes = test.module.changes(BEN);
    // Also if they are read at the same time.
    let read = || test.module.lists(BEN, Language::German, ALL);
    let (first, second, third) = tokio::join!(read(), read(), read());
    let lists = first.unwrap();
    assert_eq!(second.unwrap(), lists);
    assert_eq!(third.unwrap(), lists);
    let [own, party] = &lists.items[..] else {
        panic!("{lists:?}");
    };
    assert_eq!(
        (&*own.name, own.shared, own.mine),
        ("Meine Einkäufe", false, true)
    );
    assert_eq!(
        (&*party.name, party.shared, party.mine),
        ("Party", true, false)
    );
    assert_eq!(changes.next().await, Some(own.id));
    let categories = test.categories(BEN, own.id).await;
    assert_eq!(categories[0].name, "Obst & Gemüse");

    // Also not if it was the last one.
    test.module.delete_list(BEN, own.id).await.unwrap();
    let left = test.lists(BEN).await;
    assert_eq!(&left, std::slice::from_ref(party));
    // Who made a list on their own needs no other one.
    assert_eq!(test.lists(ANNA).await.len(), 1);
}

#[tokio::test]
async fn list_1_nothing_else_makes_a_list() {
    let test = Test::new();
    let party = test.add_list(ANNA, "Party", true).await;
    let item = test.add(BEN, party, "Chips").await;
    test.module.item(BEN, item).await.unwrap();
    test.names(BEN, party, true).await;
    let had_list = |user: &str| {
        let user = user.to_string();
        test.module.read(move |c| store::had_list(c, &user))
    };
    assert!(!had_list(BEN).await.unwrap());
    assert!(had_list(ANNA).await.unwrap());
}

#[tokio::test]
async fn list_2_nobody_else_sees_or_changes_a_private_list() {
    let test = Test::new();
    let (module, private) = (&test.module, test.add_list(ANNA, "Private", false).await);
    let wine = test.add(ANNA, private, "Wine").await;
    let bought = test.add_bought(ANNA, private, "Beer").await;
    let category = test.category(private, "Bakery").await;
    let order: Vec<_> = test.categories(ANNA, private).await;
    let order: Vec<_> = order.iter().map(|category| category.id).collect();
    let before = (
        module.items(ANNA, private, true, ALL).await.unwrap(),
        test.lists(ANNA).await,
        test.categories(ANNA, private).await,
    );

    assert!(test.lists(BEN).await.iter().all(|list| list.id != private));
    assert!(is_not_found(module.list(BEN, private).await));
    let values = || list_values("Private", false);
    assert!(is_not_found(
        module.change_list(BEN, private, values()).await
    ));
    assert!(is_not_found(module.delete_list(BEN, private).await));
    assert!(is_not_found(module.items(BEN, private, false, ALL).await));
    assert!(is_not_found(module.items(BEN, private, true, ALL).await));
    assert!(is_not_found(
        module.suggestions(BEN, private, "", ALL).await
    ));
    assert!(is_not_found(module.forget(BEN, private, bought).await));
    assert!(is_not_found(module.categories(BEN, private, ALL).await));
    let values = || category_values("New", None);
    assert!(is_not_found(
        module.add_category(BEN, private, values()).await
    ));
    let changed = module.change_category(BEN, private, category, values());
    assert!(is_not_found(changed.await));
    assert!(is_not_found(
        module.delete_category(BEN, private, category).await
    ));
    assert!(is_not_found(
        module.order_categories(BEN, private, order).await
    ));
    assert_eq!(
        unknown(module.add_item(BEN, new_item(private, "a")).await),
        &UNKNOWN_LIST
    );
    for item in [wine, bought] {
        assert!(is_not_found(module.item(BEN, item).await));
        assert!(is_not_found(
            module.change_item(BEN, item, item_values("a")).await
        ));
        assert!(is_not_found(module.set_category(BEN, item, None).await));
        assert!(is_not_found(module.check_item(BEN, item).await));
        assert!(is_not_found(module.delete_item(BEN, item).await));
    }

    let after = (
        module.items(ANNA, private, true, ALL).await.unwrap(),
        test.lists(ANNA).await,
        test.categories(ANNA, private).await,
    );
    assert_eq!(after, before);
}

#[tokio::test]
async fn list_2_everybody_changes_a_shared_list_but_only_its_owner_manages_it() {
    let test = Test::new();
    let module = &test.module;
    let party = test.add_list(ANNA, " Party ", true).await;
    test.add_list(ANNA, "Secret", false).await;

    let chips = test.add(BEN, party, "Chips").await;
    let changed = module.change_item(ANNA, chips, item_values("Crisps")).await;
    assert_eq!(changed.unwrap().name, "Crisps");
    let category = test.add_category(BEN, party, "Snacks").await;
    module
        .set_category(BEN, chips, Some(category))
        .await
        .unwrap();
    module.check_item(BEN, chips).await.unwrap();
    module.delete_item(BEN, chips).await.unwrap();

    let with_icon = ListValues {
        icon: Some("🎉".to_string()),
        ..list_values("Party", true)
    };
    let changed = module
        .change_list(BEN, party, with_icon.clone())
        .await
        .unwrap();
    assert_eq!(changed.icon.as_deref(), Some("🎉"));
    assert!(!changed.mine);
    // The answer is the same for the name of a private list, so nobody finds out that it exists.
    for values in [
        list_values("Party", false),
        list_values("Ours", true),
        list_values("Secret", true),
    ] {
        assert!(is_not_owner(module.change_list(BEN, party, values).await));
    }
    assert!(is_not_found(module.delete_list(BEN, party).await));
    assert_eq!(module.list(ANNA, party).await.unwrap().name, "Party");

    let taken = module
        .change_list(ANNA, party, list_values("Secret", true))
        .await;
    assert_eq!(exists(taken), &LIST_EXISTS);
    module
        .change_list(ANNA, party, list_values("Ours", false))
        .await
        .unwrap();
    assert!(is_not_found(
        module.change_list(BEN, party, with_icon).await
    ));
    assert!(is_not_found(module.items(BEN, party, false, ALL).await));
    module.delete_list(ANNA, party).await.unwrap();
    assert!(is_not_found(module.list(ANNA, party).await));
    assert!(is_not_found(module.delete_list(ANNA, party).await));
}

#[tokio::test]
async fn a_list_has_a_name_that_is_unique_for_its_owner() {
    let test = Test::new();
    let module = &test.module;
    let first = test.add_list(ANNA, "Food", false).await;
    let again = || module.add_list(ANNA, list_values("Food ", false), Language::English);
    assert_eq!(exists(again().await), &LIST_EXISTS);
    // Others can use the same name.
    test.add_list(BEN, "Food", true).await;
    test.add_list(ANNA, "Drinks", false).await;
    let names = test.lists(ANNA).await.into_iter();
    let names: Vec<_> = names.map(|list| (list.name, list.mine)).collect();
    let expected = [("Drinks", true), ("Food", true), ("Food", false)];
    assert_eq!(names, expected.map(|(name, mine)| (name.to_string(), mine)));

    module.delete_list(ANNA, first).await.unwrap();
    let new = again().await.unwrap();
    assert_ne!(new.id, first);
}

#[tokio::test]
async fn tells_when_a_list_was_really_changed() {
    let test = Test::new();
    let module = &test.module;
    let id = test.add_list(ANNA, "Food", false).await;
    let same = module
        .change_list(ANNA, id, list_values("Food", false))
        .await;
    assert_eq!(same.unwrap().updated_at, None);
    let changed = module
        .change_list(ANNA, id, list_values("Food", true))
        .await
        .unwrap();
    assert!(changed.updated_at > Some(changed.created_at));
    let same = module
        .change_list(ANNA, id, list_values("Food", true))
        .await;
    assert_eq!(same.unwrap(), changed);

    let item = test.add(ANNA, id, "Milk").await;
    let same = module.change_item(ANNA, item, item_values("Milk")).await;
    assert_eq!(same.unwrap().updated_at, None);
    let same = module.set_category(ANNA, item, None).await;
    assert_eq!(same.unwrap().updated_at, None);
    let mut values = item_values("Milk");
    for change in [
        |values: &mut ItemValues| values.name = "milk".to_string(),
        |values: &mut ItemValues| values.amount = Some(1.0),
        |values: &mut ItemValues| values.unit = Some("l".to_string()),
    ] {
        let before = module.item(ANNA, item).await.unwrap();
        change(&mut values);
        let after = module
            .change_item(ANNA, item, values.clone())
            .await
            .unwrap();
        assert!(after.updated_at > before.updated_at);
    }
    let bakery = test.category(id, "Bakery").await;
    let before = module.item(ANNA, item).await.unwrap();
    let after = module.set_category(ANNA, item, Some(bakery)).await.unwrap();
    assert!(after.updated_at > before.updated_at);
}

#[tokio::test]
async fn grocery_2_a_bought_item_stays_in_the_history() {
    let test = Test::new();
    let module = &test.module;
    let list = test.add_list(ANNA, "Food", false).await;
    let milk = test.add(ANNA, list, "Milk").await;
    test.add(ANNA, list, "Bread").await;
    assert_eq!(module.list(ANNA, list).await.unwrap().items, 2);
    let bought = module.check_item(ANNA, milk).await.unwrap();
    assert!(bought.checked_at.is_some() && bought.checked_at == bought.updated_at);
    assert!(is_not_found(module.check_item(ANNA, milk).await));
    assert_eq!(module.list(ANNA, list).await.unwrap().items, 1);
    assert_eq!(test.names(ANNA, list, false).await, ["Bread"]);
    assert_eq!(test.names(ANNA, list, true).await, ["Bread", "Milk"]);

    // A wrong name can still be corrected.
    let changed = module
        .change_item(ANNA, milk, item_values("Oat milk"))
        .await;
    assert_eq!(changed.unwrap().checked_at, bought.checked_at);
    // Each name only once, with the latest item, and only if it is not to buy.
    test.add_bought(ANNA, list, "Soap").await;
    let latest = test.add_bought(ANNA, list, "oat  MILK").await;
    test.add(ANNA, list, "soap").await;
    let all = module.items(ANNA, list, true, ALL).await.unwrap().items;
    let all: Vec<_> = all
        .iter()
        .map(|item| (&*item.name, item.checked_at.is_some()))
        .collect();
    assert_eq!(
        all,
        [("Bread", false), ("soap", false), ("oat  MILK", true)]
    );

    module.delete_item(ANNA, latest).await.unwrap();
    assert!(is_not_found(module.item(ANNA, latest).await));
    assert!(is_not_found(module.delete_item(ANNA, latest).await));
    assert_eq!(
        test.names(ANNA, list, true).await,
        ["Bread", "soap", "Oat milk"]
    );
}

#[tokio::test]
async fn grocery_3_suggests_earlier_items_of_the_same_list() {
    let test = Test::new();
    let module = &test.module;
    let list = test.add_list(ANNA, "Food", false).await;
    let party = test.add_list(ANNA, "Party", true).await;
    let dairy = test.category(list, "Dairy & eggs").await;
    test.add_bought(ANNA, list, "Milk").await;
    test.add_bought(ANNA, list, "Bread").await;
    let latest = NewItem {
        amount: Some(2.5),
        unit: Some("l".to_string()),
        category_id: Some(dairy),
        ..new_item(list, "milk")
    };
    let latest = test.add_item(ANNA, latest).await.id;
    // Still to buy
    assert_eq!(test.suggested(ANNA, list, "").await, ["Bread"]);
    test.buy(ANNA, latest).await;
    test.add_bought(ANNA, list, "Cheese").await;
    test.add_bought(BEN, party, "Mints").await;

    // First the name that was used most, and then the latest one.
    assert_eq!(
        test.suggested(ANNA, list, "").await,
        ["milk", "Cheese", "Bread"]
    );
    assert_eq!(test.suggested(ANNA, list, " MIL").await, ["milk"]);
    assert!(test.suggested(ANNA, list, "%").await.is_empty());
    assert_eq!(test.suggested(ANNA, party, "").await, ["Mints"]);
    let found = module.suggestions(ANNA, list, "mi", ALL).await.unwrap();
    let expected = Suggestion {
        id: latest,
        name: "milk".to_string(),
        amount: Some(2.5),
        unit: Some("l".to_string()),
        category_id: Some(dairy),
        photo_id: None,
    };
    assert_eq!(found.items, [expected]);

    // Only on its own list, and not what is still to buy.
    let again = test.add(ANNA, list, "MILK").await;
    assert!(is_not_found(module.forget(ANNA, party, latest).await));
    module.forget(ANNA, list, latest).await.unwrap();
    assert!(is_not_found(module.forget(ANNA, list, latest).await));
    assert!(is_not_found(module.forget(ANNA, list, again).await));
    assert_eq!(
        test.names(ANNA, list, true).await,
        ["MILK", "Cheese", "Bread"]
    );
    test.buy(ANNA, again).await;
    assert_eq!(test.suggested(ANNA, list, "milk").await, ["MILK"]);
    // A deleted item was a mistake.
    let mistake = test.add(ANNA, list, "Mlik").await;
    module.delete_item(ANNA, mistake).await.unwrap();
    assert!(test.suggested(ANNA, list, "ml").await.is_empty());

    // A shared list has the same ones for everybody.
    assert_eq!(test.suggested(BEN, party, "").await, ["Mints"]);
    let mints = module.suggestions(BEN, party, "", ALL).await.unwrap().items[0].id;
    module.forget(BEN, party, mints).await.unwrap();
    assert!(test.suggested(ANNA, party, "").await.is_empty());
}

#[tokio::test]
async fn grocery_5_a_list_has_its_items_in_the_order_of_its_categories() {
    let test = Test::new();
    let module = &test.module;
    let list = test.add_list(ANNA, "Food", false).await;
    let in_category = async |name: &str, category: &str| {
        let category_id = Some(test.category(list, category).await);
        let item = NewItem {
            category_id,
            ..new_item(list, name)
        };
        test.add_item(ANNA, item).await.id
    };
    test.add(ANNA, list, "Candles").await;
    in_category("Soap", "Household").await;
    let rolls = in_category("Rolls", "Bakery").await;
    let buns = in_category("Buns", "Bakery").await;
    in_category("Bread", "Bakery").await;
    in_category("Cake", "Bakery").await;
    test.buy(ANNA, rolls).await;
    test.buy(ANNA, buns).await;
    // Within a category, the bought ones are last, and start with the latest one.
    let expected = ["Bread", "Cake", "Buns", "Rolls", "Soap", "Candles"];
    assert_eq!(test.names(ANNA, list, true).await, expected);

    let mut ids: Vec<_> = test.categories(ANNA, list).await;
    ids.reverse();
    let reversed: Vec<_> = ids.iter().map(|category| category.id).collect();
    let ordered = module
        .order_categories(ANNA, list, reversed.clone())
        .await
        .unwrap();
    assert_eq!(ordered.items, ids);
    assert_eq!(ordered.pagination.total, 9);
    let expected = ["Soap", "Bread", "Cake", "Candles"];
    assert_eq!(test.names(ANNA, list, false).await, expected);

    let wrong = [
        vec![],
        reversed[1..].to_vec(),
        [&reversed[..], &reversed[..1]].concat(),
        [&reversed[1..], &reversed[1..2]].concat(),
        [&reversed[1..], &[4711]].concat(),
    ];
    for ids in wrong {
        let error = invalid(module.order_categories(ANNA, list, ids).await);
        assert_eq!(error, [&INVALID_CATEGORY_ORDER]);
    }
    assert_eq!(test.categories(ANNA, list).await, ids);
}

#[tokio::test]
async fn grocery_5_a_new_list_starts_with_default_categories() {
    let test = Test::new();
    let list = test.add_list(ANNA, "Food", false).await;
    let categories = test.categories(ANNA, list).await.into_iter();
    let categories: Vec<_> = categories
        .map(|c| format!("{} {}", c.icon.unwrap(), c.name))
        .collect();
    let expected = [
        "🥦 Fruit & vegetables",
        "🥖 Bakery",
        "🧀 Dairy & eggs",
        "🥩 Meat & fish",
        "🥫 Pantry",
        "🧊 Frozen",
        "🥤 Drinks",
        "🧻 Household",
        "🛒 Other",
    ];
    assert_eq!(categories, expected);
    let values = list_values("Essen", false);
    let list = test
        .module
        .add_list(ANNA, values, Language::German)
        .await
        .unwrap()
        .id;
    assert_eq!(test.categories(ANNA, list).await[0].name, "Obst & Gemüse");
}

#[tokio::test]
async fn grocery_5_each_list_has_its_own_categories() {
    let test = Test::new();
    let module = &test.module;
    let own = test.add_list(ANNA, "Food", false).await;
    let party = test.add_list(ANNA, "Party", true).await;
    let values = category_values(" Snacks ", Some("🍿"));
    let snacks = module.add_category(ANNA, party, values).await.unwrap();
    assert_eq!(
        (&*snacks.name, snacks.icon.as_deref()),
        ("Snacks", Some("🍿"))
    );
    assert_eq!(test.categories(BEN, party).await.last(), Some(&snacks));

    // Names are the same in upper and lower case.
    let again = module
        .add_category(ANNA, party, category_values("SNACKS", None))
        .await;
    assert_eq!(exists(again), &CATEGORY_EXISTS);
    let dips = test.add_category(BEN, party, "Dips").await;
    let again = module.change_category(BEN, party, dips, category_values("snacks", None));
    assert_eq!(exists(again.await), &CATEGORY_EXISTS);
    let renamed = module.change_category(BEN, party, dips, category_values("dips", None));
    assert_eq!(renamed.await.unwrap().name, "dips");
    let wrong_list = module.change_category(ANNA, own, dips, category_values("a", None));
    assert!(is_not_found(wrong_list.await));
    assert!(is_not_found(module.delete_category(ANNA, own, dips).await));

    // Only the categories of its own list can be used.
    let chips = test.add(BEN, party, "Chips").await;
    let bakery = Some(test.category(own, "Bakery").await);
    let wrong = NewItem {
        category_id: bakery,
        ..new_item(party, "Bread")
    };
    assert_eq!(
        unknown(module.add_item(ANNA, wrong).await),
        &UNKNOWN_CATEGORY
    );
    assert_eq!(
        unknown(module.set_category(ANNA, chips, bakery).await),
        &UNKNOWN_CATEGORY
    );
    let wrong = ItemValues {
        category_id: bakery,
        ..item_values("Bread")
    };
    assert_eq!(
        unknown(module.change_item(ANNA, chips, wrong).await),
        &UNKNOWN_CATEGORY
    );
    module
        .set_category(BEN, chips, Some(snacks.id))
        .await
        .unwrap();
    test.buy(BEN, chips).await;

    // A new item gets the one of the latest item with this name on the list.
    let again = test.add_item(ANNA, new_item(party, "chips")).await;
    assert_eq!(again.category_id, Some(snacks.id));
    assert_eq!(
        test.add_item(ANNA, new_item(own, "chips"))
            .await
            .category_id,
        None
    );
    test.buy(ANNA, again.id).await;
    let other = NewItem {
        category_id: Some(dips),
        ..new_item(party, "Chips")
    };
    let other = test.add_item(ANNA, other).await;
    assert_eq!(other.category_id, Some(dips));

    module.delete_category(BEN, party, dips).await.unwrap();
    assert!(is_not_found(module.delete_category(BEN, party, dips).await));
    let without = module.item(ANNA, other.id).await.unwrap();
    assert_eq!(without.category_id, None);
    assert!(without.updated_at.is_some());
    assert_eq!(
        unknown(module.set_category(BEN, chips, Some(dips)).await),
        &UNKNOWN_CATEGORY
    );
    // The deleted one does not prevent a new one.
    test.add_category(BEN, party, "Dips").await;
}

#[tokio::test]
async fn a_user_has_a_limited_number_of_lists() {
    let test = Test::new();
    test.add_list(BEN, "Party", true).await;
    let mut lists = Vec::new();
    for number in 0..values::MAX_LISTS {
        lists.push(test.add_list(ANNA, &number.to_string(), false).await);
    }
    let add = || {
        let values = list_values("Last", false);
        test.module.add_list(ANNA, values, Language::English)
    };
    assert_eq!(full(add().await), &TOO_MANY_LISTS);
    test.add_list(BEN, "Food", false).await;
    test.module.delete_list(ANNA, lists[0]).await.unwrap();
    add().await.unwrap();
}

#[tokio::test]
async fn a_list_has_a_limited_number_of_items_to_buy() {
    let test = Test::new();
    let list = test.add_list(ANNA, "Food", false).await;
    let other = test.add_list(ANNA, "Other", false).await;
    let mut items = Vec::new();
    for number in 0..values::MAX_ITEMS {
        items.push(test.add(ANNA, list, &number.to_string()).await);
    }
    let add = || test.module.add_item(ANNA, new_item(list, "Last"));
    assert_eq!(full(add().await), &TOO_MANY_ITEMS);
    test.add(ANNA, other, "Last").await;
    test.buy(ANNA, items[0]).await;
    add().await.unwrap();
    assert_eq!(full(add().await), &TOO_MANY_ITEMS);
    test.module.delete_item(ANNA, items[1]).await.unwrap();
    add().await.unwrap();
}

#[tokio::test]
async fn a_list_has_a_limited_number_of_categories() {
    let test = Test::new();
    let list = test.add_list(ANNA, "Food", false).await;
    for number in 9..values::MAX_CATEGORIES {
        test.add_category(ANNA, list, &number.to_string()).await;
    }
    let add = || {
        test.module
            .add_category(ANNA, list, category_values("Last", None))
    };
    assert_eq!(full(add().await), &TOO_MANY_CATEGORIES);
    let first = test.category(list, "Bakery").await;
    test.module
        .delete_category(ANNA, list, first)
        .await
        .unwrap();
    add().await.unwrap();
    assert_eq!(
        test.categories(ANNA, list).await.last().unwrap().name,
        "Last"
    );
}

#[tokio::test]
async fn reads_one_page_after_the_other() {
    let test = Test::new();
    let module = &test.module;
    let list = test.add_list(ANNA, "Food", false).await;
    let mut ids = Vec::new();
    for number in 1..=7 {
        ids.push(test.add(ANNA, list, &format!("Item {number}")).await);
    }
    for id in &ids[..2] {
        test.buy(ANNA, *id).await;
    }
    test.add(ANNA, list, "Item 2").await;
    module.delete_item(ANNA, ids[2]).await.unwrap();
    for (checked, expected) in [(false, "45672"), (true, "456721")] {
        let mut names = String::new();
        for offset in (0..8).step_by(2) {
            let page = PageRequest { offset, limit: 2 };
            let page = module.items(ANNA, list, checked, page).await.unwrap();
            let Pagination { limit, total, .. } = page.pagination;
            assert_eq!((page.pagination.offset, limit), (offset, 2));
            assert_eq!(total, expected.len() as i64);
            names.extend(page.items.iter().map(|item| item.name.replace("Item ", "")));
        }
        assert_eq!(names, expected);
    }
    let page = PageRequest {
        offset: 1,
        limit: 2,
    };
    let categories = module.categories(ANNA, list, page).await.unwrap();
    assert_eq!(
        (&*categories.items[0].name, categories.pagination.total),
        ("Bakery", 9)
    );
    test.add_list(ANNA, "Party", false).await;
    test.add_list(ANNA, "A", false).await;
    let lists = module.lists(ANNA, Language::English, page).await.unwrap();
    let names: Vec<_> = lists.items.iter().map(|list| &*list.name).collect();
    assert_eq!((names, lists.pagination.total), (vec!["Food", "Party"], 3));
    let page = PageRequest {
        offset: 0,
        limit: 1,
    };
    test.add_bought(ANNA, list, "Other").await;
    let suggestions = module.suggestions(ANNA, list, "", page).await.unwrap();
    assert_eq!(
        (suggestions.items.len(), suggestions.pagination.total),
        (1, 2)
    );
}

async fn assert_changes(changes: &mut ListChanges, expected: &[i64]) {
    for (index, expected) in expected.iter().enumerate() {
        let next = timeout(Duration::from_secs(5), changes.next()).await;
        assert_eq!(
            next.expect("a change is missing"),
            Some(*expected),
            "{index}"
        );
    }
    let more = timeout(Duration::from_millis(50), changes.next()).await;
    assert!(more.is_err(), "{more:?}");
}

#[tokio::test]
async fn list_3_reports_each_change_to_all_who_see_the_list() {
    let test = Test::new();
    let module = &test.module;
    let mut of_ben = module.changes(BEN);
    let mut of_anna = module.changes(ANNA);
    let private = test.add_list(ANNA, "Private", false).await;
    test.add(ANNA, private, "Wine").await;
    let party = test.add_list(ANNA, "Party", true).await;
    let mut expected = vec![party];
    let item = test.add(ANNA, party, "Chips").await;
    module
        .change_item(BEN, item, item_values("Crisps"))
        .await
        .unwrap();
    let category = test.add_category(BEN, party, "Snacks").await;
    let values = category_values("Salty", None);
    module
        .change_category(BEN, party, category, values)
        .await
        .unwrap();
    module
        .set_category(BEN, item, Some(category))
        .await
        .unwrap();
    let order: Vec<_> = test.categories(BEN, party).await;
    let order = order.iter().rev().map(|category| category.id).collect();
    module.order_categories(BEN, party, order).await.unwrap();
    module.delete_category(BEN, party, category).await.unwrap();
    module.check_item(BEN, item).await.unwrap();
    module.forget(BEN, party, item).await.unwrap();
    let item = test.add(BEN, party, "Dip").await;
    module.delete_item(BEN, item).await.unwrap();
    module
        .change_list(BEN, party, list_values("Party", true))
        .await
        .unwrap();
    expected.resize(13, party);
    // What fails is no change.
    module.check_item(BEN, item).await.unwrap_err();
    assert_changes(&mut of_ben, &expected).await;
    expected.splice(0..0, [private, private]);
    assert_changes(&mut of_anna, &expected).await;
}

#[tokio::test]
async fn list_3_reports_lists_that_were_deleted_or_unshared() {
    let test = Test::new();
    let module = &test.module;
    let party = test.add_list(ANNA, "Party", true).await;
    let picnic = test.add_list(ANNA, "Picnic", true).await;
    let private = test.add_list(ANNA, "Private", false).await;
    let mut changes = module.changes(BEN);
    module
        .change_list(ANNA, party, list_values("Party", false))
        .await
        .unwrap();
    // Not anymore, because it is private now.
    module
        .change_list(ANNA, party, list_values("Ours", false))
        .await
        .unwrap();
    test.add(ANNA, party, "Wine").await;
    module.delete_list(ANNA, private).await.unwrap();
    module.delete_list(ANNA, picnic).await.unwrap();
    assert_changes(&mut changes, &[party, picnic]).await;
}

#[tokio::test]
async fn list_3_ends_if_changes_were_missed() {
    let test = Test::new();
    let mut changes = test.module.changes(ANNA);
    let list = test.add_list(ANNA, "Food", false).await;
    // Interrupted while it waits for the database.
    let module = test.module.clone();
    let mut context = Context::from_waker(Waker::noop());
    let mut next = Box::pin(changes.next());
    let poll = |_: &Connection| Ok(next.as_mut().poll(&mut context).is_pending());
    assert!(module.storage.database.read(poll).unwrap());
    drop(next);
    assert_changes(&mut changes, &[list]).await;
    for _ in 0..300 {
        test.module.notifier.changed(list);
    }
    assert_eq!(changes.next().await, None);
}

#[tokio::test]
async fn module_4_the_health_tells_no_names() {
    let test = Test::new();
    test.add_list(ANNA, "Food", false).await;
    let deleted = test.add_list(BEN, "Other", false).await;
    test.module.delete_list(BEN, deleted).await.unwrap();
    test.add_photo(ANNA).await;
    let health = test.module.health().await;
    assert_eq!(health.status, HealthStatus::Healthy);
    let expected = Health::new(
        HealthStatus::Healthy,
        GroceryDetails {
            lists: Some(1),
            photos: Some(1),
            error: None,
        },
    );
    assert_eq!(health, expected);
}

#[tokio::test]
async fn data_2_everything_is_kept_encrypted() {
    let directory = TempDir::new().unwrap();
    let [first, second] = ["0123456789abcdef", "fedcba9876543210"].map(key);
    let data = ControllerDataDirectory::new(directory.path());
    assert!(!GroceryStorage::exists(&data).unwrap());
    let module = open(&directory);
    assert!(GroceryStorage::exists(&data).unwrap());
    let values = list_values("a-name-that-must-not-be-readable", false);
    let list = module
        .add_list(ANNA, values, Language::English)
        .await
        .unwrap();
    start(&module).await;
    let content = image(64, 32, ImageFormat::Png);
    let photo = module.add_photo(ANNA, content.as_slice()).await.unwrap();
    drop(module);
    let path = directory.path().join("modules/grocery/default");
    let mut names = Vec::new();
    let mut directories = vec![path.clone()];
    while let Some(directory) = directories.pop() {
        for file in std::fs::read_dir(directory).unwrap() {
            let file = file.unwrap().path();
            if file.is_dir() {
                directories.push(file);
                continue;
            }
            let stored = std::fs::read(&file).unwrap();
            // The start of the photo is long enough that it is never part of random data.
            let texts = [
                b"a-name-that-must-not-be-readable",
                ANNA.as_bytes(),
                b"\x89PNG\r\n\x1a\n",
            ];
            for text in texts {
                assert!(
                    !stored.windows(text.len()).any(|part| part == text),
                    "{file:?}"
                );
            }
            let name = file.strip_prefix(&path).unwrap().to_str().unwrap();
            names.push(name.to_string());
        }
    }
    names.retain(|name| !name.starts_with("photos/"));
    names.sort();
    assert_eq!(names, ["grocery.db", "grocery.key"]);

    let keys = [second.clone(), first.clone()];
    // Again, as if it was interrupted before the rest of a rotation.
    for changed in [1, 0] {
        let storage = storage(&directory, &keys).unwrap();
        let (progress, _steps) = Progress::new();
        storage.start(progress.clone()).await.unwrap();
        let change = storage.change_storage_key(&first, &second, progress);
        assert_eq!(change.await.unwrap().changed, changed);
    }
    assert!(storage(&directory, &[first]).is_err());
    let module = GroceryModule::new(
        storage(&directory, &[second]).unwrap(),
        NoSettings,
        Arc::new(TestAi::default()),
        Arc::new(TestUsers::default()),
        WithAi,
    );
    assert_eq!(module.list(ANNA, list.id).await.unwrap(), list);
    start(&module).await;
    let stored = module.own_photo(ANNA, photo.id, None).await.unwrap();
    assert_eq!(bytes(stored).await, content);
}

async fn bytes(mut photo: PhotoContent) -> Vec<u8> {
    let mut content = Vec::new();
    photo.content.read_to_end(&mut content).await.unwrap();
    assert_eq!(content.len() as u64, photo.size);
    content
}

#[tokio::test]
async fn grocery_4_a_photo_is_checked_and_belongs_to_its_user() {
    let test = Test::new();
    let photo = test.add_photo(ANNA).await;
    let module = &test.module;
    let content = image(600, 300, ImageFormat::Jpeg);
    let stored = module.own_photo(ANNA, photo, None).await.unwrap();
    assert_eq!(stored.content_type, "image/jpeg");
    assert_eq!(bytes(stored).await, content);
    // The smallest copy that is large enough.
    for (size, width) in [
        (1, 128),
        (128, 128),
        (129, 256),
        (480, 480),
        (481, 600),
        (1025, 600),
    ] {
        // The second time, it already exists.
        for _ in 0..2 {
            let copy = module.own_photo(ANNA, photo, Some(size)).await.unwrap();
            assert_eq!(copy.content_type, "image/jpeg");
            let copy = image::load_from_memory(&bytes(copy).await).unwrap();
            assert_eq!(copy.width(), width);
        }
    }
    let missing = [(BEN, photo), (ANNA, photo + 1)];
    for (user, id) in missing {
        assert!(is_not_found(module.own_photo(user, id, None).await));
        assert!(is_not_found(module.own_photo(user, id, Some(128)).await));
    }

    let max = usize::try_from(MAX_PHOTO_SIZE).unwrap();
    // Behind the image, where nobody looks at it.
    let mut large = content;
    large.resize(max, 0);
    module.add_photo(ANNA, large.as_slice()).await.unwrap();
    large.push(0);
    let error = module.add_photo(ANNA, large.as_slice()).await.unwrap_err();
    assert!(matches!(error, GroceryError::TooLarge));
    let error = module.add_photo(ANNA, &b"text"[..]).await.unwrap_err();
    assert!(matches!(error, GroceryError::UnsupportedType));
    // Nothing is left of those that were rejected.
    assert_eq!(test.objects().await, 2 + 4);
}

#[tokio::test]
async fn a_photo_that_can_not_be_read_has_no_copy() {
    let test = Test::new();
    start(&test.module).await;
    let mut content = image(300, 300, ImageFormat::Png);
    content.truncate(60);
    let photo = test
        .module
        .add_photo(ANNA, content.as_slice())
        .await
        .unwrap()
        .id;
    for _ in 0..2 {
        assert!(is_not_found(
            test.module.own_photo(ANNA, photo, Some(128)).await
        ));
    }
    assert_eq!(test.objects().await, 2);
    // It is not tried again, also if it would work now.
    let photos = &test.module.storage.photos;
    let stored = test.module.stored_photo(ANNA, photo).await.unwrap();
    let key = format!("{}/content", stored.object).parse().unwrap();
    let readable = image(300, 300, ImageFormat::Png);
    (photos.objects.put_object(&key, readable.as_slice()).await).unwrap();
    assert!(is_not_found(
        test.module.own_photo(ANNA, photo, Some(128)).await
    ));
    (photos.objects.put_object(&key, content.as_slice()).await).unwrap();
    let stored = test.module.own_photo(ANNA, photo, None).await.unwrap();
    assert_eq!(bytes(stored).await, content);
}

#[tokio::test]
async fn grocery_4_who_sees_the_list_sees_the_photo() {
    let test = Test::new();
    let module = &test.module;
    let list = test.add_list(ANNA, "Food", true).await;
    let private = test.add_list(ANNA, "Gifts", false).await;
    let (photo, other) = (test.add_photo(ANNA).await, test.add_photo(BEN).await);
    let milk = test.add(ANNA, list, "Milk").await;
    let gift = test.add(ANNA, private, "Milk").await;
    for item in [milk, gift] {
        let item = module.set_photo(ANNA, item, Some(photo)).await.unwrap();
        assert_eq!(item.photo_id, Some(photo));
        assert!(item.updated_at.is_some());
    }
    let item_photo =
        async |user, item, photo| module.item_photo(user, item, photo, Some(128)).await;
    assert!(item_photo(BEN, milk, photo).await.is_ok());
    assert!(is_not_found(item_photo(BEN, gift, photo).await));
    // Only the photo of this item.
    assert!(is_not_found(item_photo(BEN, milk, other).await));
    assert!(is_not_found(item_photo(ANNA, milk, other).await));

    // Nobody can use a photo of somebody else, also if they see it.
    for (user, item, photo) in [(ANNA, milk, other), (BEN, milk, photo), (ANNA, milk, 99)] {
        let error = module.set_photo(user, item, Some(photo)).await.unwrap_err();
        assert!(matches!(error, GroceryError::Unknown(text) if text == &NOT_A_PHOTO));
    }
    assert!(is_not_found(module.set_photo(BEN, gift, Some(other)).await));
    assert!(is_not_found(module.set_photo(BEN, gift, None).await));

    // A new item gets it, but only on the same list.
    test.buy(BEN, milk).await;
    let [suggestion] = &module.suggestions(BEN, list, "", ALL).await.unwrap().items[..] else {
        panic!("only the milk was bought");
    };
    assert_eq!(suggestion.photo_id, Some(photo));
    let again = test.add_item(BEN, new_item(list, "milk")).await;
    assert_eq!(again.photo_id, Some(photo));
    let party = test.add_list(ANNA, "Party", true).await;
    assert_eq!(
        test.add_item(ANNA, new_item(party, "Milk")).await.photo_id,
        None
    );

    let item = module.set_photo(BEN, again.id, Some(other)).await.unwrap();
    assert_eq!(item.photo_id, Some(other));
    let item = module.set_photo(ANNA, again.id, None).await.unwrap();
    assert_eq!(item.photo_id, None);
    assert!(is_not_found(item_photo(ANNA, again.id, other).await));
    module.delete_item(ANNA, milk).await.unwrap();
    assert!(is_not_found(item_photo(ANNA, milk, photo).await));
}

#[tokio::test]
async fn grocery_7_photos_without_an_item_are_deleted_after_a_day() {
    const DAY: i64 = 24 * 60 * 60 * 1000;
    let test = Test::new();
    let module = &test.module;
    let list = test.add_list(ANNA, "Food", false).await;
    let [unused, bought, replaced, deleted] = [
        test.add_photo(ANNA).await,
        test.add_photo(ANNA).await,
        test.add_photo(ANNA).await,
        test.add_photo(ANNA).await,
    ];
    let mut items = Vec::new();
    for (name, photo) in [("a", bought), ("b", replaced), ("c", deleted)] {
        let item = test.add(ANNA, list, name).await;
        module.set_photo(ANNA, item, Some(photo)).await.unwrap();
        items.push(item);
    }
    test.buy(ANNA, items[0]).await;
    module.own_photo(ANNA, unused, Some(128)).await.unwrap();
    assert_eq!(test.objects().await, 5);

    let exists = async |photo| module.own_photo(ANNA, photo, None).await.is_ok();
    test.pass(DAY - 60_000);
    module.clean_up().await.unwrap();
    assert!(exists(unused).await);
    test.pass(60_000);
    module.clean_up().await.unwrap();
    assert!(!exists(unused).await);
    assert_eq!(test.objects().await, 3);

    // The day begins when no item has it anymore.
    module.set_photo(ANNA, items[1], None).await.unwrap();
    module.delete_item(ANNA, items[2]).await.unwrap();
    module.clean_up().await.unwrap();
    test.pass(DAY - 60_000);
    module.clean_up().await.unwrap();
    assert!(exists(replaced).await && exists(deleted).await);
    // It is used again in the meantime.
    module
        .set_photo(ANNA, items[1], Some(replaced))
        .await
        .unwrap();
    test.pass(60_000);
    module.clean_up().await.unwrap();
    assert!(exists(replaced).await && exists(bought).await && !exists(deleted).await);
    assert_eq!(test.objects().await, 2);
    module.delete_list(ANNA, list).await.unwrap();
    module.clean_up().await.unwrap();
    test.pass(DAY);
    module.clean_up().await.unwrap();
    assert_eq!(test.objects().await, 0);
}

#[tokio::test]
async fn deletes_what_an_interrupted_upload_left() {
    let test = Test::new();
    let photo = test.add_photo(ANNA).await;
    let objects = &test.module.storage.photos.objects;
    let key = "unknown/content".parse().unwrap();
    objects.put_object(&key, &b"a"[..]).await.unwrap();
    let now = time_since_1970();
    test.now.store(now.as_millis() as i64, Ordering::Relaxed);
    let list = test.add_list(ANNA, "Food", false).await;
    let item = test.add(ANNA, list, "Milk").await;
    test.module
        .set_photo(ANNA, item, Some(photo))
        .await
        .unwrap();
    // It could still be running.
    test.module.clean_up().await.unwrap();
    assert_eq!(test.objects().await, 2);
    test.pass(25 * 60 * 60 * 1000);
    test.module.clean_up().await.unwrap();
    assert_eq!(test.objects().await, 1);
}

/// They are listed in several parts, which are small in tests.
#[tokio::test]
async fn deletes_everything_that_many_interrupted_uploads_left() {
    let test = Test::new();
    start(&test.module).await;
    let objects = &test.module.storage.photos.objects;
    for index in 0..5 {
        for object in ["unknown", "known"] {
            let key = format!("{object}-{index}/content").parse().unwrap();
            objects.put_object(&key, &b"a"[..]).await.unwrap();
        }
    }
    let photos = &test.module.storage.photos;
    let known = |object: &str| object.starts_with("known");
    photos.delete_unknown(known, 0).await.unwrap();
    assert_eq!(test.objects().await, 10);
    photos.delete_unknown(known, i64::MAX).await.unwrap();
    let left = objects.list_objects("", None, 100).await.unwrap().objects;
    assert_eq!(left.len(), 5);
    assert!(left.iter().all(|stored| known(stored.key.as_str())));
}

#[tokio::test]
async fn accepts_no_photo_if_the_disk_is_almost_full() {
    let directory = TempDir::new().unwrap();
    let mut storage = storage(&directory, &[key("0123456789abcdef")]).unwrap();
    storage.photos.min_free_space = u64::MAX;
    let module = GroceryModule::new(
        storage,
        NoSettings,
        Arc::new(TestAi::default()),
        Arc::new(TestUsers::default()),
        WithAi,
    );
    start(&module).await;
    let content = image(8, 8, ImageFormat::Png);
    let error = module
        .add_photo(ANNA, content.as_slice())
        .await
        .unwrap_err();
    assert!(matches!(error, GroceryError::NoRoom(text) if text == &NO_ROOM));
    // The limit of the lists is lower.
    let list = list_values("Food", false);
    module
        .add_list(ANNA, list, Language::English)
        .await
        .unwrap();
}

#[tokio::test]
async fn photos_that_are_uploaded_now_count_as_stored() {
    let directory = TempDir::new().unwrap();
    let mut storage = storage(&directory, &[key("0123456789abcdef")]).unwrap();
    // Other programs can use some space during the test.
    let free = storage.photos.free_space();
    storage.photos.min_free_space = free / 2;
    let module = GroceryModule::new(
        storage,
        NoSettings,
        Arc::new(TestAi::default()),
        Arc::new(TestUsers::default()),
        WithAi,
    );
    start(&module).await;
    let content = image(8, 8, ImageFormat::Png);
    let photos = &module.storage.photos;
    let others = vec![photos.uploads.clone(); (free / MAX_PHOTO_SIZE) as usize];
    let error = module.add_photo(ANNA, content.as_slice()).await;
    assert!(matches!(error, Err(GroceryError::NoRoom(_))));
    drop(others);
    module.add_photo(ANNA, content.as_slice()).await.unwrap();
}

#[tokio::test]
async fn adds_nothing_if_the_disk_is_almost_full() {
    let mut test = Test::new();
    let list = test.add_list(ANNA, "Food", false).await;
    let item = test.add(ANNA, list, "Milk").await;
    Arc::get_mut(&mut test.module).unwrap().min_free_space = u64::MAX;
    let module = &test.module;
    let errors = [
        (module
            .add_list(ANNA, list_values("Other", false), Language::English)
            .await)
            .err(),
        module.add_item(ANNA, new_item(list, "Bread")).await.err(),
        (module
            .add_category(ANNA, list, category_values("Other", None))
            .await)
            .err(),
    ];
    for error in errors {
        assert!(matches!(error, Some(GroceryError::NoRoom(text)) if text == &NO_ROOM_ON_LISTS));
    }
    // Everything else still works.
    module.check_item(ANNA, item).await.unwrap();
    module.delete_list(ANNA, list).await.unwrap();
}

#[tokio::test]
async fn grocery_4_others_and_the_ai_do_not_get_the_place_of_a_photo() {
    let test = Test::new();
    start(&test.module).await;
    for format in [
        ImageFormat::Jpeg,
        ImageFormat::Png,
        ImageFormat::WebP,
        ImageFormat::Gif,
    ] {
        let content = with_camera_data(&image(64, 32, format), format);
        let photo = test
            .module
            .add_photo(ANNA, content.as_slice())
            .await
            .unwrap();
        let stored = test.module.stored_photo(ANNA, photo.id).await.unwrap();
        // What the AI gets.
        let read = test
            .module
            .storage
            .photos
            .read(&stored.object)
            .await
            .unwrap()
            .unwrap();
        assert!(has_secret(&content) && !has_secret(&read), "{format:?}");
        let shown = test.module.own_photo(ANNA, photo.id, None).await.unwrap();
        assert!(bytes(shown).await == read);
    }
}

#[tokio::test]
async fn makes_only_some_copies_at_the_same_time() {
    let test = Test::new();
    let photo = test.add_photo(ANNA).await;
    let photos = &test.module.storage.photos;
    let waiting = photos.waiting.clone().try_acquire_many_owned(8).unwrap();
    let copy = async || test.module.own_photo(ANNA, photo, Some(128)).await;
    assert!(matches!(copy().await, Err(GroceryError::Busy)));
    // The photo itself can still be read.
    assert!(test.module.own_photo(ANNA, photo, None).await.is_ok());
    drop(waiting);
    copy().await.unwrap();
    let _waiting = photos.waiting.clone().try_acquire_many_owned(8).unwrap();
    copy().await.unwrap();
}

const DAY: i64 = 24 * 60 * 60 * 1000;
const ADMIN: &str = "admin@example.org";

#[tokio::test]
async fn list_4_private_lists_and_photos_are_deleted_after_30_days() {
    let test = Test::new();
    let module = &test.module;
    let users = |users: Option<Vec<&'static str>>| *test.users.0.lock().unwrap() = users;
    let private = test.add_list(ANNA, "Gifts", false).await;
    let shared = test.add_list(ANNA, "Food", true).await;
    let mut photos = Vec::new();
    for list in [private, shared] {
        let photo = test.add_photo(ANNA).await;
        let item = test.add(ANNA, list, "Milk").await;
        module.set_photo(ANNA, item, Some(photo)).await.unwrap();
        photos.push(photo);
    }
    let of_ben = test.add_list(BEN, "Gifts", false).await;
    let of_admin = test.add_list(ADMIN, "Gifts", false).await;
    let exists = async |user, list| module.list(user, list).await.is_ok();

    users(Some(vec![BEN]));
    module.clean_up().await.unwrap();
    test.pass(29 * DAY);
    module.clean_up().await.unwrap();
    assert!(exists(ANNA, private).await);
    // Added again, so the time starts again when they are deleted the next time.
    users(Some(vec![ANNA, BEN]));
    module.clean_up().await.unwrap();
    test.pass(2 * DAY);
    module.clean_up().await.unwrap();
    users(Some(vec![BEN]));
    module.clean_up().await.unwrap();
    test.pass(29 * DAY);
    module.clean_up().await.unwrap();
    assert!(exists(ANNA, private).await);
    test.pass(2 * DAY);
    // It is not known who still exists.
    users(None);
    module.clean_up().await.unwrap();
    assert!(exists(ANNA, private).await);

    users(Some(vec![BEN]));
    // After a restart, the node possibly does not know yet that somebody was added again.
    module.missing.lock().unwrap().clear();
    module.clean_up().await.unwrap();
    assert!(exists(ANNA, private).await);
    module.clean_up().await.unwrap();
    assert!(!exists(ANNA, private).await && exists(ANNA, shared).await);
    let photo = async |id| module.own_photo(ANNA, id, None).await.is_ok();
    assert!(!photo(photos[0]).await && photo(photos[1]).await);
    // Only of this user.
    assert!(exists(BEN, of_ben).await && exists(ADMIN, of_admin).await);
}

#[tokio::test]
async fn list_4_lists_of_administrators_always_stay() {
    let test = Test::new();
    start(&test.module).await;
    let list = test.add_list(ANNA, "Gifts", false).await;
    test.module.clean_up().await.unwrap();
    // Can still log in without being a user, so they are an administrator.
    *test.users.0.lock().unwrap() = Some(Vec::new());
    test.module.clean_up().await.unwrap();
    test.lists(ANNA).await;
    test.pass(31 * DAY);
    test.module.clean_up().await.unwrap();
    test.module.clean_up().await.unwrap();
    test.module.list(ANNA, list).await.unwrap();
}

#[tokio::test]
async fn list_4_a_shared_list_of_a_deleted_user_gets_another_owner() {
    let test = Test::new();
    let module = &test.module;
    start(module).await;
    let shared = test.add_list(ANNA, "Food", true).await;
    let private = test.add_list(ANNA, "Gifts", false).await;
    let set_owner = async |list, owner| module.set_owner(ADMIN, list, owner).await;
    let is_exists = |result, expected: &Text| matches!(result, Err(GroceryError::Exists(text)) if text == expected);
    assert!(is_exists(set_owner(shared, BEN).await, &OWNER_EXISTS));
    *test.users.0.lock().unwrap() = Some(vec![BEN]);
    module.clean_up().await.unwrap();
    assert!(module.list(BEN, shared).await.unwrap().owner_deleted);
    assert!(is_not_found(set_owner(private, BEN).await));
    assert!(is_not_found(set_owner(99, BEN).await));
    for unknown in [ANNA, ADMIN, "ben"] {
        let error = set_owner(shared, unknown).await.unwrap_err();
        assert!(matches!(error, GroceryError::Unknown(text) if text == &UNKNOWN_USER));
    }
    let same_name = test.add_list(BEN, "Food", false).await;
    assert!(is_exists(set_owner(shared, BEN).await, &OWNER_HAS_LIST));
    module.delete_list(BEN, same_name).await.unwrap();

    let mut changes = module.changes(BEN);
    let list = set_owner(shared, " Ben@example.org").await.unwrap();
    assert!(!list.mine && !list.owner_deleted);
    assert_changes(&mut changes, &[shared]).await;
    module
        .change_list(BEN, shared, list_values("Ours", false))
        .await
        .unwrap();
    assert!(is_not_found(set_owner(shared, BEN).await));

    // Added again since the last time it was checked.
    let other = test.add_list(ADMIN, "Other", true).await;
    assert!(is_exists(set_owner(other, BEN).await, &OWNER_EXISTS));

    // The list was already marked.
    let marked = test.add_list(BEN, "Marked", true).await;
    *test.users.0.lock().unwrap() = Some(vec![ANNA]);
    module.clean_up().await.unwrap();
    assert!(module.list(ANNA, marked).await.unwrap().owner_deleted);
    *test.users.0.lock().unwrap() = Some(vec![ANNA, BEN]);
    assert!(is_exists(set_owner(marked, ANNA).await, &OWNER_EXISTS));
}

#[test]
fn times_always_have_the_same_length() {
    for (time, expected) in [
        (0, "1970-01-01T00:00:00.000Z"),
        (1_793_260_800_007, "2026-10-29T08:00:00.007Z"),
    ] {
        let time = Time(time);
        let mut text = Vec::new();
        time.serialize(&mut serde_json::Serializer::new(&mut text))
            .unwrap();
        assert_eq!(String::from_utf8(text).unwrap(), format!("\"{expected}\""));
    }
}

#[tokio::test]
async fn grocery_7_the_ai_only_proposes_items() {
    let directory = TempDir::new().unwrap();
    let storage = storage(&directory, &[key("0123456789abcdef")]).unwrap();
    let ai = Arc::new(TestAi::default());
    let module = GroceryModule::new(
        storage,
        NoSettings,
        ai.clone(),
        Arc::new(TestUsers::default()),
        WithAi,
    );
    start(&module).await;
    let content = image(600, 300, ImageFormat::Png);
    let photo = module.add_photo(ANNA, content.as_slice()).await.unwrap().id;
    let list = list_values("Food", true);
    let list = module
        .add_list(ANNA, list, Language::English)
        .await
        .unwrap()
        .id;
    let item = module
        .add_item(ANNA, new_item(list, "Milk"))
        .await
        .unwrap()
        .id;
    module.set_photo(ANNA, item, Some(photo)).await.unwrap();

    // Also if the user sees it on a list, somebody else pays with their limit.
    assert!(is_not_found(module.discover(BEN, Some(BEN), photo).await));
    for (error, code) in [
        (OpenRouterError::Off, "grocery.ai_off"),
        (OpenRouterError::NoKey, "grocery.no_api_key"),
    ] {
        *ai.error.lock().unwrap() = Some(error);
        assert!(!module.has_ai().await);
        let error = module.discover(ANNA, Some(ANNA), photo).await.unwrap_err();
        assert!(matches!(error, GroceryError::NoAi(text) if text.code == code));
    }
    *ai.error.lock().unwrap() = None;
    // An administrator has set it up, but the user has not turned it on.
    for account in [None, Some("carl")] {
        assert!(!module.wants_ai(account).await.unwrap());
        let error = module.discover(ANNA, account, photo).await.unwrap_err();
        assert!(matches!(error, GroceryError::NoAi(text) if text == &AI_OFF_FOR_USER));
    }
    let error = module.discover(ANNA, Some("damaged"), photo).await;
    assert!(matches!(error, Err(GroceryError::Failed(_))));
    assert!(module.wants_ai(Some(ANNA)).await.unwrap());
    // Nothing was sent, not even when the photo was given to an item.
    assert_eq!(ai.asked.load(Ordering::Relaxed), 0);

    assert!(module.has_ai().await);
    let found = module.discover(ANNA, Some(ANNA), photo).await.unwrap();
    assert_eq!(found[0].name, "image/png");
    assert_eq!(found[0].amount, Some(content.len() as f64));
    assert_eq!(
        module
            .items(ANNA, list, true, ALL)
            .await
            .unwrap()
            .items
            .len(),
        1
    );
    ai.fails.store(true, Ordering::Relaxed);
    let error = module.discover(ANNA, Some(ANNA), photo).await.unwrap_err();
    assert!(matches!(error, GroceryError::NotDiscovered(_)));
    ai.fails.store(false, Ordering::Relaxed);
    for _ in 0..28 {
        module.discover(ANNA, Some(ANNA), photo).await.unwrap();
    }
    let error = module.discover(ANNA, Some(ANNA), photo).await.unwrap_err();
    assert!(matches!(error, GroceryError::TooManyDiscoveries));
    assert_eq!(ai.asked.load(Ordering::Relaxed), 30);
}

#[tokio::test]
async fn module_8_deletes_no_photos_while_it_is_off() {
    let directory = TempDir::new().unwrap();
    let storage = storage(&directory, &[key("0123456789abcdef")]).unwrap();
    let (is_on, now) = (
        Arc::new(AtomicBool::new(false)),
        Arc::new(AtomicI64::new(0)),
    );
    let clock = {
        let now = now.clone();
        Box::new(move || now.load(Ordering::Relaxed))
    };
    let module = GroceryModule::with_clock(
        storage,
        Switch(is_on.clone()),
        Arc::new(TestAi::default()),
        Arc::new(TestUsers::default()),
        WithAi,
        clock,
    );
    let module = Arc::new(module);
    start(&module).await;
    let content = image(10, 10, ImageFormat::Png);
    let photo = module.add_photo(ANNA, content.as_slice()).await.unwrap().id;
    now.store(KEEP_UNUSED_PHOTOS.as_millis() as i64, Ordering::Relaxed);
    let run = async || {
        let work = module.clone().start();
        assert!(timeout(Duration::from_millis(300), work).await.is_err());
        module.own_photo(ANNA, photo, None).await.is_ok()
    };
    assert!(run().await);
    is_on.store(true, Ordering::Relaxed);
    assert!(!run().await);
}
