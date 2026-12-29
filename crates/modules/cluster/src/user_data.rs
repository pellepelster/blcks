//! Stores what the modules know about each user on all nodes, below the user, so that all of it can be deleted
//! with them (DATA-5).

use std::io;
use std::time::Duration;

use blcks_base::{check_id, problem_of_id};
use blcks_module::{ModuleId, ModuleType};
use blcks_raft::{KeyValueStore, WriteError};
use serde::{Deserialize, Serialize};

use tokio::time::sleep;

use crate::settings::{MAX_ATTEMPTS, PREFIX, RETRY_DELAY, key_of};

/// How long expired data is still stored, in seconds. So that a node whose clock is behind does not take it
/// for data that never existed.
const KEEP_DURATION: u64 = 60 * 60;

/// What an entry belongs to. Made from the id of a user, or from it and a name if a user can have several.
#[derive(Clone, Copy, Debug)]
pub struct UserDataKey<'a> {
    user: &'a str,
    name: Option<&'a str>,
}

impl<'a> From<&'a str> for UserDataKey<'a> {
    fn from(user: &'a str) -> Self {
        Self { user, name: None }
    }
}

impl<'a> From<(&'a str, &'a str)> for UserDataKey<'a> {
    fn from((user, name): (&'a str, &'a str)) -> Self {
        let name = Some(name);
        Self { user, name }
    }
}

/// Data that is only valid for some time.
#[derive(Serialize, Deserialize)]
struct Temporary {
    /// In seconds since 1970.
    expires_at: u64,
    /// `None` once it was used.
    value: Option<String>,
}

/// What is known about data that has not expired.
#[derive(Clone, Debug, PartialEq, Eq)]
pub enum TemporaryData {
    Unused(String),
    Used,
}

/// One list of one module, and no others. A list has either permanent or temporary data. Reads the data as
/// this node knows it, which can lag behind the leader. A change returns once a majority has stored it.
///
/// Users have the id of their account, never their email address. An id or a name that is not valid (NAMING-1)
/// has no data, and can not get some. All times are in seconds since 1970.
pub struct UserDataStore {
    store: KeyValueStore,
    /// What the keys of all users start with.
    prefix: String,
}

impl UserDataStore {
    /// Panics if the name of the list is not valid (NAMING-1).
    pub(crate) fn new(
        store: KeyValueStore,
        module_type: ModuleType,
        id: ModuleId,
        list: &'static str,
    ) -> Self {
        check_id(list);
        Self {
            store,
            prefix: format!("{}/{list}/", key_of(module_type, id)),
        }
    }

    pub async fn get(&self, key: impl Into<UserDataKey<'_>>) -> io::Result<Option<String>> {
        match self.key(key.into()) {
            Ok(key) => self.store.get(key).await,
            Err(_) => Ok(None),
        }
    }

    /// Adds the data, or overwrites it.
    pub async fn set(
        &self,
        key: impl Into<UserDataKey<'_>>,
        value: String,
    ) -> Result<(), WriteError> {
        self.store.set(self.key(key.into())?, value).await
    }

    /// Changes existing data, and returns whether there is some. Never adds data again that others delete at
    /// the same time, and never overwrites their changes: then `change` is called again with the new value.
    pub async fn update(
        &self,
        key: impl Into<UserDataKey<'_>>,
        change: impl Fn(&str) -> Result<String, String>,
    ) -> Result<bool, WriteError> {
        let Ok(key) = self.key(key.into()) else {
            return Ok(false);
        };
        let mut attempts = 1;
        loop {
            let Some(stored) = self.store.get(key.clone()).await.map_err(failed)? else {
                return Ok(false);
            };
            let value = change(&stored).map_err(WriteError::Failed)?;
            match (self.store.replace(key.clone(), Some(stored), value)).await {
                Err(WriteError::Changed) if attempts < MAX_ATTEMPTS => {
                    attempts += 1;
                    sleep(RETRY_DELAY).await;
                }
                result => return result.map(|()| true),
            }
        }
    }

    /// Also succeeds if there is nothing, because this node possibly does not know it yet.
    pub async fn delete(&self, key: impl Into<UserDataKey<'_>>) -> Result<(), WriteError> {
        match self.key(key.into()) {
            Ok(key) => self.store.delete(key).await,
            Err(_) => Ok(()),
        }
    }

    /// Adds data that is only valid for some time, or overwrites it. Also deletes what has expired in this
    /// list, of all users.
    pub async fn set_temporary(
        &self,
        key: impl Into<UserDataKey<'_>>,
        value: String,
        now: u64,
        duration: Duration,
    ) -> Result<(), WriteError> {
        let key = self.key(key.into())?;
        let value = Temporary {
            expires_at: now.saturating_add(duration.as_secs()),
            value: Some(value),
        };
        self.store.set(key, value.to_text()).await?;
        // Can be done the next time too.
        if let Err(error) = self.delete_expired(now).await {
            eprintln!("could not delete expired data of users: {error}");
        }
        Ok(())
    }

    /// `None` if there is nothing, or if it has expired.
    pub async fn get_temporary(
        &self,
        key: impl Into<UserDataKey<'_>>,
        now: u64,
    ) -> io::Result<Option<TemporaryData>> {
        let Some(stored) = self.get(key).await? else {
            return Ok(None);
        };
        let data = Temporary::parse(&stored)?;
        Ok((now < data.expires_at).then_some(match data.value {
            Some(value) => TemporaryData::Unused(value),
            None => TemporaryData::Used,
        }))
    }

    /// Returns what `accept` makes of the data, which only works once on all nodes. `None` if `accept` does
    /// not want it, then it stays unused. Also `None` if there is nothing, if it has expired or was already
    /// used, or if this node does not know it yet.
    pub async fn use_once<T>(
        &self,
        key: impl Into<UserDataKey<'_>>,
        now: u64,
        accept: impl FnOnce(&str) -> Option<T>,
    ) -> Result<Option<T>, WriteError> {
        let Ok(key) = self.key(key.into()) else {
            return Ok(None);
        };
        let Some(stored) = self.store.get(key.clone()).await.map_err(failed)? else {
            return Ok(None);
        };
        let data = Temporary::parse(&stored).map_err(failed)?;
        let value = data.value.filter(|_| now < data.expires_at);
        let Some(accepted) = value.and_then(|value| accept(&value)) else {
            return Ok(None);
        };
        let used = Temporary {
            expires_at: data.expires_at,
            value: None,
        };
        // Only one can change it, so nobody else gets it.
        match (self.store.replace(key, Some(stored), used.to_text())).await {
            Ok(()) => Ok(Some(accepted)),
            Err(WriteError::Changed) => Ok(None),
            Err(error) => Err(error),
        }
    }

    async fn delete_expired(&self, now: u64) -> Result<(), WriteError> {
        let all = self.store.list(self.prefix.clone()).await;
        for (key, stored) in all.map_err(failed)? {
            // What is damaged is of no use anymore.
            let expires_at = Temporary::parse(&stored).map_or(0, |data| data.expires_at);
            if expires_at.saturating_add(KEEP_DURATION) < now {
                self.store.delete(key).await?;
            }
        }
        Ok(())
    }

    /// Fails if a part is not valid, because the data could be below another key then.
    fn key(&self, key: UserDataKey<'_>) -> Result<String, WriteError> {
        let parts = [Some(key.user), key.name];
        if let Some(problem) = parts.into_iter().flatten().find_map(problem_of_id) {
            return Err(WriteError::Failed(problem.to_string()));
        }
        let name = key.name.map(|name| format!("/{name}")).unwrap_or_default();
        Ok(format!("{}{}{name}", self.prefix, key.user))
    }
}

impl Temporary {
    fn parse(stored: &str) -> io::Result<Self> {
        // The error could show a part of the value.
        serde_json::from_str(stored).map_err(|_| io::Error::other("the stored data is damaged"))
    }

    fn to_text(&self) -> String {
        serde_json::to_string(self).expect("it only has a number and a text")
    }
}

fn failed(error: io::Error) -> WriteError {
    WriteError::Failed(error.to_string())
}

/// Deletes all data about users who do not exist anymore. Also of modules that only other nodes have.
pub struct UserDataCleaner(KeyValueStore);

impl UserDataCleaner {
    pub(crate) fn new(store: KeyValueStore) -> Self {
        Self(store)
    }

    /// Everything that this node knows about, in all lists of all modules, also the account itself. Succeeds
    /// if there is nothing.
    pub async fn delete(&self, user: &str) -> Result<(), WriteError> {
        for (key, _) in self.0.list(PREFIX.to_string()).await.map_err(failed)? {
            // modules/<type>/<id>/<list>/<user>, possibly with /<name>
            if key.split('/').nth(4) == Some(user) {
                self.0.delete(key).await?;
            }
        }
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use std::cell::Cell;

    use tempfile::TempDir;

    use super::*;
    use crate::settings::tests::start;

    const FIRST: ModuleType = ModuleType::new("first");
    const NOW: u64 = 1_800_000_000;
    const MINUTE: Duration = Duration::from_secs(60);

    fn store(pairs: &KeyValueStore) -> UserDataStore {
        UserDataStore::new(pairs.clone(), FIRST, ModuleId::DEFAULT, "list")
    }

    fn unused(value: &str) -> Option<TemporaryData> {
        Some(TemporaryData::Unused(value.to_string()))
    }

    #[tokio::test]
    async fn data_5_each_user_has_own_data_below_the_key_of_the_module() {
        let directory = TempDir::new().unwrap();
        let pairs = start(&directory).await;
        let data = store(&pairs);
        data.set("u1", "1".to_string()).await.unwrap();
        data.set(("u1", "a"), "2".to_string()).await.unwrap();
        data.set("u2", "3".to_string()).await.unwrap();
        for (key, expected) in [("u1", "1"), ("u1/a", "2"), ("u2", "3")] {
            let stored = pairs.get(format!("modules/first/default/list/{key}")).await;
            assert_eq!(stored.unwrap().unwrap(), expected);
        }
        assert_eq!(data.get("u1").await.unwrap().unwrap(), "1");
        assert_eq!(data.get(("u1", "a")).await.unwrap().unwrap(), "2");
        assert_eq!(data.get(("u2", "a")).await.unwrap(), None);
        let other = UserDataStore::new(pairs.clone(), FIRST, ModuleId::DEFAULT, "list-2");
        assert_eq!(other.get("u1").await.unwrap(), None);

        data.delete("u1").await.unwrap();
        data.delete("u1").await.unwrap();
        assert_eq!(data.get("u1").await.unwrap(), None);
        assert_eq!(data.get(("u1", "a")).await.unwrap().unwrap(), "2");
    }

    #[tokio::test]
    async fn naming_1_a_name_never_leads_to_other_data() {
        let directory = TempDir::new().unwrap();
        let pairs = start(&directory).await;
        let data = store(&pairs);
        data.set(("u1", "a"), "1".to_string()).await.unwrap();
        for user in ["u1/a", "", "u1/", "../list/u1", "ada@example.org", "U1"] {
            assert_eq!(data.get(user).await.unwrap(), None, "{user}");
            assert_eq!(data.get_temporary(user, NOW).await.unwrap(), None);
            assert_eq!(data.use_once(user, NOW, |_| Some(())).await.unwrap(), None);
            assert!(!data.update(user, |_| Ok(String::new())).await.unwrap());
            assert!(data.set(user, String::new()).await.is_err());
            let result = data.set_temporary(user, String::new(), NOW, MINUTE).await;
            assert!(result.is_err());
            data.delete(user).await.unwrap();
        }
        assert!(data.set(("u1", "a/b"), String::new()).await.is_err());
        assert_eq!(data.get(("u1", "a")).await.unwrap().unwrap(), "1");
        let all = pairs.list("modules/first/".to_string()).await.unwrap();
        assert_eq!(all.len(), 1);
    }

    #[tokio::test]
    async fn changes_at_the_same_time_do_not_get_lost() {
        let directory = TempDir::new().unwrap();
        let data = store(&start(&directory).await);
        let add =
            |text: &'static str| data.update("u1", move |stored| Ok(format!("{stored}{text}")));
        assert!(!add("a").await.unwrap());
        assert_eq!(data.get("u1").await.unwrap(), None);
        data.set("u1", String::new()).await.unwrap();
        let results = tokio::join!(add("a"), add("b"), add("c"));
        assert!(results.0.unwrap() && results.1.unwrap() && results.2.unwrap());
        let mut stored: Vec<_> = data.get("u1").await.unwrap().unwrap().chars().collect();
        stored.sort();
        assert_eq!(stored, ['a', 'b', 'c']);
        let result = data.update("u1", |_| Err("no".to_string())).await;
        assert_eq!(result.unwrap_err().to_string(), "no");
    }

    #[tokio::test]
    async fn temporary_data_can_be_used_once() {
        let directory = TempDir::new().unwrap();
        let pairs = start(&directory).await;
        // Like on two nodes.
        let (data, other) = (store(&pairs), store(&pairs));
        let set = |value: &str| data.set_temporary("u1", value.to_string(), NOW, MINUTE);
        let any = |value: &str| Some(value.to_string());
        assert_eq!(data.use_once("u1", NOW, any).await.unwrap(), None);
        set("a").await.unwrap();
        assert_eq!(data.get_temporary("u1", NOW).await.unwrap(), unused("a"));
        // Stays unused if it is the wrong one.
        let refuse = |_: &str| None::<()>;
        assert_eq!(data.use_once("u1", NOW, refuse).await.unwrap(), None);

        let (first, second) = tokio::join!(
            data.use_once("u1", NOW, any),
            other.use_once("u1", NOW, any)
        );
        let used: Vec<_> = [first, second]
            .into_iter()
            .filter_map(Result::unwrap)
            .collect();
        assert_eq!(used, ["a"]);
        let is_asked = Cell::new(false);
        let result = data.use_once("u1", NOW, |_| {
            is_asked.set(true);
            Some(())
        });
        assert_eq!(result.await.unwrap(), None);
        assert!(!is_asked.get());
        let stored = data.get_temporary("u1", NOW).await.unwrap();
        assert_eq!(stored, Some(TemporaryData::Used));
        // The value is gone.
        let stored = data.get("u1").await.unwrap().unwrap();
        assert_eq!(stored, r#"{"expires_at":1800000060,"value":null}"#);

        set("b").await.unwrap();
        assert_eq!(other.use_once("u1", NOW, any).await.unwrap(), any("b"));
    }

    #[tokio::test]
    async fn temporary_data_expires_and_is_deleted_later() {
        let directory = TempDir::new().unwrap();
        let pairs = start(&directory).await;
        let data = store(&pairs);
        let set = |user: &'static str, now| data.set_temporary(user, "a".to_string(), now, MINUTE);
        set("u1", NOW).await.unwrap();
        let end = NOW + 60;
        assert_eq!(
            data.get_temporary("u1", end - 1).await.unwrap(),
            unused("a")
        );
        assert_eq!(data.get_temporary("u1", end).await.unwrap(), None);
        assert_eq!(data.use_once("u1", end, |_| Some(())).await.unwrap(), None);

        data.set("damaged", "{".to_string()).await.unwrap();
        assert!(data.get_temporary("damaged", NOW).await.is_err());
        assert!(data.use_once("damaged", NOW, |_| Some(())).await.is_err());
        // Not the data of others.
        let other = "modules/first/default/other/u1".to_string();
        pairs.set(other.clone(), "{}".to_string()).await.unwrap();
        set("u2", end + KEEP_DURATION).await.unwrap();
        assert!(data.get("u1").await.unwrap().is_some());
        assert_eq!(data.get("damaged").await.unwrap(), None);
        set("u2", end + KEEP_DURATION + 1).await.unwrap();
        assert_eq!(data.get("u1").await.unwrap(), None);
        assert!(data.get("u2").await.unwrap().is_some());
        assert!(pairs.get(other).await.unwrap().is_some());
    }

    #[tokio::test]
    async fn settings_2_deletes_the_data_of_one_user_in_all_modules() {
        let directory = TempDir::new().unwrap();
        let pairs = start(&directory).await;
        let deleted = [
            "modules/first/default/user-settings/u1",
            "modules/second/other/user-settings/u1",
            "modules/first/default/other/u1",
            "modules/first/default/other/u1/a",
        ];
        let kept = [
            "modules/first/default",
            "modules/first/default/user-settings",
            "modules/first/default/user-settings/u11",
            "modules/first/default/user-settings/u2/u1",
            "modules/first/default/u1",
            "modules/user-settings/u1",
            "other/first/default/user-settings/u1",
        ];
        for key in deleted.iter().chain(&kept) {
            pairs.set(key.to_string(), "{}".to_string()).await.unwrap();
        }
        let cleaner = UserDataCleaner::new(pairs.clone());
        cleaner.delete("u1").await.unwrap();
        cleaner.delete("u1").await.unwrap();
        for key in deleted {
            assert_eq!(pairs.get(key.to_string()).await.unwrap(), None, "{key}");
        }
        for key in kept {
            assert!(pairs.get(key.to_string()).await.unwrap().is_some(), "{key}");
        }
    }
}
