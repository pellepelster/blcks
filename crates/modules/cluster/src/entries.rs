//! The lists of the modules on all nodes, each entry with its own key (DATA-5).

use blcks_base::check_id;
use blcks_module::{ModuleId, ModuleType};
use blcks_raft::{KeyValueList, KeyValueStore};

use crate::keys::key_of;

/// One list of one module, and no others. Panics if the name of the list is not valid (NAMING-1).
pub(crate) fn list_of(
    store: KeyValueStore,
    module_type: ModuleType,
    id: ModuleId,
    list: &'static str,
) -> KeyValueList {
    check_id(list);
    store.below(format!("{}/{list}/", key_of(module_type, id)))
}

#[cfg(test)]
mod tests {
    use std::collections::BTreeMap;

    use blcks_raft::WriteError;
    use tempfile::TempDir;

    use super::*;
    use crate::keys::PREFIX;
    use crate::tests::start;

    const FIRST: ModuleType = ModuleType::new("first");

    #[tokio::test]
    async fn data_5_a_module_gets_only_the_entries_of_its_own_list() {
        let directory = TempDir::new().unwrap();
        let pairs = start(&directory).await;
        let of = |module_type, id, list| list_of(pairs.clone(), module_type, id, list);
        let own = of(FIRST, ModuleId::DEFAULT, "list");
        assert!(own.list().await.unwrap().is_empty());
        let others = [
            of(FIRST, ModuleId::DEFAULT, "list-2"),
            of(FIRST, ModuleId::new("other"), "list"),
            of(ModuleType::new("second"), ModuleId::DEFAULT, "list"),
        ];
        for other in &others {
            other.add("a", "other".to_string()).await.unwrap();
        }
        // The settings are next to it.
        let setting = "modules/first/default/list".to_string();
        pairs.set(setting, "setting".to_string()).await.unwrap();
        assert!(own.list().await.unwrap().is_empty());

        own.add("b", "1".to_string()).await.unwrap();
        let key = "modules/first/default/list/b".to_string();
        assert_eq!(pairs.get(key.clone()).await.unwrap().unwrap(), "1");
        // The API does not show it.
        assert!(key.starts_with(PREFIX));
        let expected = BTreeMap::from([("b".to_string(), "1".to_string())]);
        assert_eq!(own.list().await.unwrap(), expected);

        own.delete("a").await.unwrap();
        own.delete("b").await.unwrap();
        assert!(own.list().await.unwrap().is_empty());
        for other in &others {
            assert_eq!(other.list().await.unwrap().len(), 1);
        }
    }

    #[tokio::test]
    async fn data_5_entries_that_are_added_at_the_same_time_do_not_get_lost() {
        let directory = TempDir::new().unwrap();
        let pairs = start(&directory).await;
        let store = list_of(pairs, FIRST, ModuleId::DEFAULT, "list");
        let add = async |name: &str, value: &str| store.add(name, value.to_string()).await;
        let both = tokio::join!(add("a", "1"), add("b", "2"));
        assert!(both.0.is_ok() && both.1.is_ok());
        // Only the first one of the same name.
        let both = tokio::join!(add("c", "3"), add("c", "4"));
        let (added, error) = match both {
            (Ok(()), Err(error)) => ("3", error),
            (Err(error), Ok(())) => ("4", error),
            both => panic!("{both:?}"),
        };
        assert!(matches!(error, WriteError::Changed), "{error}");
        let values: Vec<_> = store.list().await.unwrap().into_values().collect();
        assert_eq!(values, ["1", "2", added]);
    }

    #[tokio::test]
    async fn data_5_changes_of_the_same_entry_do_not_get_lost() {
        let directory = TempDir::new().unwrap();
        let pairs = start(&directory).await;
        let store = list_of(pairs, FIRST, ModuleId::DEFAULT, "list");
        let append = async |text: &str| {
            let change = |old: &str| Ok(format!("{old}{text}"));
            store.update_existing("a", change).await
        };
        assert!(!append("1").await.unwrap());
        assert_eq!(store.get("a").await.unwrap(), None);
        store.add("a", "0".to_string()).await.unwrap();
        let both = tokio::join!(append("1"), append("2"));
        assert!(both.0.unwrap() && both.1.unwrap());
        let value = store.get("a").await.unwrap().unwrap();
        assert!(["012", "021"].contains(&&*value), "{value}");

        let wrong = store
            .update_existing("a", |_| Err("wrong".to_string()))
            .await;
        assert_eq!(wrong.unwrap_err().to_string(), "wrong");
        assert_eq!(store.get("a").await.unwrap().unwrap(), value);
    }
}
