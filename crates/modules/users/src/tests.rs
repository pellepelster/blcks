use blcks_module::HealthStatus;
use blcks_module_cluster::testing;
use blcks_raft::KeyValueStore;
use serde_json::{Value, json};
use tempfile::TempDir;

use super::*;

const ADA: &str = "ada@example.org";

async fn start(directory: &TempDir) -> (UsersModule, KeyValueStore) {
    let (cluster, pairs) = testing::start(directory.path()).await;
    (UsersModule::new(&cluster), pairs)
}

fn key(id: &str) -> String {
    format!("modules/users/default/accounts/{id}")
}

fn emails(users: Vec<User>) -> Vec<String> {
    users.into_iter().map(|user| user.email).collect()
}

#[tokio::test]
async fn data_5_each_user_is_an_own_entry() {
    let directory = TempDir::new().unwrap();
    let (users, pairs) = start(&directory).await;
    assert_eq!(users.list().await.unwrap(), []);

    let zoe = users.add(" Zoe@Example.org ", "  Zoë \n").await.unwrap();
    let ada = users.add(ADA, " ").await.unwrap();
    assert_eq!(
        (zoe.email.as_str(), zoe.name.as_deref()),
        ("zoe@example.org", Some("Zoë"))
    );
    assert_eq!((ada.email.as_str(), ada.name.as_deref()), (ADA, None));
    // Must never change, because the stored users are found by it: "u" and the start of the SHA-256.
    assert_eq!(ada.id, "ucfe00dde46ef942601ffafb9e2825e80");
    let stored = pairs.get(key(&zoe.id)).await.unwrap().unwrap();
    let mut stored: Value = serde_json::from_str(&stored).unwrap();
    assert_eq!(stored["sessions"].take().as_str().unwrap().len(), 32);
    let expected =
        json!({ "email": "zoe@example.org", "name": "Zoë", "added": zoe.added, "sessions": null });
    assert_eq!(stored, expected);
    assert_eq!(zoe.added.len(), "2026-01-31T12:00:00Z".len());
    assert!(zoe.added.starts_with("20") && zoe.added.ends_with('Z'));
    // Sorted by the address.
    assert_eq!(users.list().await.unwrap(), [ada.clone(), zoe.clone()]);

    users.delete(&zoe.id).await.unwrap();
    users.delete(&zoe.id).await.unwrap();
    assert_eq!(users.list().await.unwrap(), [ada]);
    assert_eq!(users.add("zoe@example.org", "").await.unwrap().id, zoe.id);
}

#[tokio::test]
async fn an_address_is_only_once_in_the_list() {
    let directory = TempDir::new().unwrap();
    let (users, _) = start(&directory).await;
    let both = tokio::join!(users.add(ADA, "1"), users.add("ADA@example.org", "2"));
    let (added, error) = match both {
        (Ok(user), Err(error)) | (Err(error), Ok(user)) => (user, error),
        both => panic!("{both:?}"),
    };
    assert!(matches!(error, AddError::Exists), "{error}");
    let error = users.add(ADA, "3").await.unwrap_err();
    assert!(matches!(error, AddError::Exists), "{error}");
    assert_eq!(users.list().await.unwrap(), [added]);

    let both = tokio::join!(
        users.add("b@example.org", ""),
        users.add("c@example.org", "")
    );
    assert!(both.0.is_ok() && both.1.is_ok());
    let all = emails(users.list().await.unwrap());
    assert_eq!(all, [ADA, "b@example.org", "c@example.org"]);
}

fn fields(error: AddError) -> Vec<String> {
    let AddError::Invalid(problems) = error else {
        panic!("the values were valid: {error}");
    };
    let fields = problems.iter().map(|problem| problem.field().unwrap());
    fields.map(str::to_string).collect()
}

#[tokio::test]
async fn api_5_tells_everything_that_is_wrong_with_a_user() {
    let directory = TempDir::new().unwrap();
    let (users, _) = start(&directory).await;
    for address in ["", "ada", "ada@", "a@b@c", "Ada <ada@example.org>"] {
        let error = users.add(address, "").await.unwrap_err();
        assert_eq!(fields(error), ["email"], "{address}");
    }
    for name in ["a\nb".to_string(), "ä".repeat(65)] {
        let error = users.add(ADA, &name).await.unwrap_err();
        assert_eq!(fields(error), ["name"], "{name}");
    }
    let error = users.add("ada", "a\nb").await.unwrap_err();
    assert_eq!(fields(error), ["email", "name"]);
    assert_eq!(users.list().await.unwrap(), []);
    assert!(users.add(ADA, &"ä".repeat(64)).await.is_ok());
}

#[tokio::test]
async fn the_number_of_users_is_limited() {
    let directory = TempDir::new().unwrap();
    let (users, pairs) = start(&directory).await;
    // Damaged ones also need space. Many at the same time are faster.
    let mut adding = tokio::task::JoinSet::new();
    for number in 1..MAX_USERS {
        let pairs = pairs.clone();
        adding.spawn(async move { pairs.set(key(&number.to_string()), String::new()).await });
    }
    assert!(adding.join_all().await.iter().all(Result::is_ok));
    let ada = users.add(ADA, "").await.unwrap();
    let error = users.add("b@example.org", "").await.unwrap_err();
    assert!(matches!(error, AddError::Full), "{error}");
    let error = users.add(ADA, "").await.unwrap_err();
    assert!(matches!(error, AddError::Exists), "{error}");
    users.delete(&ada.id).await.unwrap();
    assert!(users.add("b@example.org", "").await.is_ok());
}

#[tokio::test]
async fn module_4_damaged_users_do_not_hide_the_others() {
    let directory = TempDir::new().unwrap();
    let (users, pairs) = start(&directory).await;
    let health = |status, count: usize, error: Option<&str>| {
        Health::new(status, json!({ "users": count, "error": error }))
    };
    assert_eq!(users.health().await, health(HealthStatus::Healthy, 0, None));
    users.add(ADA, "").await.unwrap();
    // From a newer version.
    let newer = json!({ "email": "b@example.org", "added": "", "new": 1 }).to_string();
    pairs.set(key("newer"), newer).await.unwrap();
    assert_eq!(users.health().await, health(HealthStatus::Healthy, 2, None));

    let damaged = json!({ "email": "c@example.org" }).to_string();
    pairs.set(key("damaged"), damaged).await.unwrap();
    assert_eq!(emails(users.list().await.unwrap()), [ADA, "b@example.org"]);
    let error = Some("1 stored users are damaged");
    assert_eq!(
        users.health().await,
        health(HealthStatus::Degraded, 2, error)
    );
}

#[tokio::test]
async fn the_sessions_of_a_user_can_be_ended() {
    let directory = TempDir::new().unwrap();
    let (users, pairs) = start(&directory).await;
    let find = async |address: &str| users.find(address).await.unwrap();
    assert_eq!(find(ADA).await, None);
    assert!(!users.sign_out("unknown").await.unwrap());
    assert_eq!(users.list().await.unwrap(), []);
    let ada = users.add(ADA, "").await.unwrap();
    let zoe = users.add("zoe@example.org", "").await.unwrap();
    let (first, other) = (
        find(ADA).await.unwrap(),
        find("zoe@example.org").await.unwrap(),
    );
    assert_eq!((&first.id, &other.id), (&ada.id, &zoe.id));
    assert!(first.sessions != other.sessions && !first.sessions.is_empty());
    assert_eq!(find(ADA).await.unwrap(), first);

    assert!(users.sign_out(&ada.id).await.unwrap());
    let second = find(ADA).await.unwrap();
    assert_ne!(second.sessions, first.sessions);
    assert_eq!(find("zoe@example.org").await.unwrap(), other);
    assert_eq!(users.list().await.unwrap(), [ada.clone(), zoe]);

    // Otherwise the sessions from before the deletion would be valid again.
    users.delete(&ada.id).await.unwrap();
    assert_eq!(find(ADA).await, None);
    users.add(ADA, "").await.unwrap();
    let third = find(ADA).await.unwrap();
    assert!(third.sessions != first.sessions && third.sessions != second.sessions);

    // From an older version, with a field of a newer one.
    let stored = json!({ "email": ADA, "added": "", "new": 1 }).to_string();
    pairs.set(key(&ada.id), stored).await.unwrap();
    assert_eq!(find(ADA).await.unwrap().sessions, "");
    assert!(users.sign_out(&ada.id).await.unwrap());
    assert!(!find(ADA).await.unwrap().sessions.is_empty());
    let stored = pairs.get(key(&ada.id)).await.unwrap().unwrap();
    assert_eq!(serde_json::from_str::<Value>(&stored).unwrap()["new"], 1);

    pairs
        .set(key(&ada.id), "private".to_string())
        .await
        .unwrap();
    assert_eq!(find(ADA).await, None);
    let error = users.sign_out(&ada.id).await.unwrap_err();
    assert_eq!(error.to_string(), "the stored user is damaged");
}

#[tokio::test]
async fn settings_2_the_settings_of_a_user_are_deleted_with_them() {
    let directory = TempDir::new().unwrap();
    let (users, pairs) = start(&directory).await;
    let ada = users.add(ADA, "").await.unwrap();
    let zoe = users.add("zoe@example.org", "").await.unwrap();
    let settings = |user: &User| format!("modules/other/default/settings/{}", user.id);
    let store = async |user| {
        let stored = pairs.set(settings(user), "{}".to_string()).await;
        stored.unwrap();
    };
    store(&ada).await;
    store(&zoe).await;
    users.delete(&ada.id).await.unwrap();
    assert_eq!(pairs.get(settings(&ada)).await.unwrap(), None);
    assert!(pairs.get(settings(&zoe)).await.unwrap().is_some());

    // Saved by a node that did not know yet that the user was deleted.
    store(&ada).await;
    users.add(ADA, "").await.unwrap();
    assert_eq!(pairs.get(settings(&ada)).await.unwrap(), None);
    // Nothing happens to a user who is already there.
    store(&zoe).await;
    users.add("zoe@example.org", "").await.unwrap_err();
    assert!(pairs.get(settings(&zoe)).await.unwrap().is_some());
}

#[tokio::test]
async fn all_data_about_a_user_is_deleted_with_them() {
    let directory = TempDir::new().unwrap();
    let (users, pairs) = start(&directory).await;
    let ada = users.add(ADA, "").await.unwrap();
    let keys = ["other/default/codes/", "third/second/list/"];
    let keys = keys.map(|key| format!("modules/{key}{}", ada.id));
    let named = format!("{}/name", keys[1]);
    for key in keys.iter().chain([&named]) {
        pairs.set(key.clone(), "{}".to_string()).await.unwrap();
    }
    users.delete(&ada.id).await.unwrap();
    let left = pairs.list("modules/".to_string()).await.unwrap();
    assert!(left.iter().all(|(key, _)| !key.contains(&ada.id)));
    // Also while there is old data, the account of a new user stays.
    pairs.set(named.clone(), "{}".to_string()).await.unwrap();
    users.add(ADA, "").await.unwrap();
    assert_eq!(pairs.get(named).await.unwrap(), None);
    assert_eq!(users.list().await.unwrap().len(), 1);
}

/// The one that is slower must not delete the user of the other one.
#[tokio::test(flavor = "multi_thread", worker_threads = 4)]
async fn only_one_of_two_can_add_an_address() {
    let directory = TempDir::new().unwrap();
    let (users, pairs) = start(&directory).await;
    for index in 0..100 {
        let email = format!("{index}@example.org");
        let second = async {
            tokio::time::sleep(std::time::Duration::from_micros(index * 60)).await;
            users.add(&email, "2").await
        };
        let both = tokio::join!(users.add(&email, "1"), second);
        let ((Ok(user), Err(error)) | (Err(error), Ok(user))) = both else {
            panic!("{both:?}");
        };
        assert!(matches!(error, AddError::Exists), "{error}");
        assert!(pairs.get(key(&user.id)).await.unwrap().is_some());
    }
}

#[tokio::test]
async fn a_new_user_gets_nothing_of_a_deleted_one() {
    let directory = TempDir::new().unwrap();
    let (users, pairs) = start(&directory).await;
    let id = users.add(ADA, "").await.unwrap().id;
    users.delete(&id).await.unwrap();
    // Left over, because another node did not know it yet.
    let old = format!("modules/first/default/users/{id}");
    pairs.set(old.clone(), "{}".to_string()).await.unwrap();
    let user = users.add(ADA, "").await.unwrap();
    assert_eq!(pairs.get(old).await.unwrap(), None);
    assert_eq!(users.list().await.unwrap(), [user]);
}
