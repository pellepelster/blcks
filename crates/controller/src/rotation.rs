//! Changes the secret that everything in the data directory is encrypted with.
//!
//! Only the data keys are encrypted again (DATA-2). This can be interrupted at any time, and is
//! continued by starting it again with the same secrets.

use std::path::Path;

use blcks_encryption::envelope::StorageKey;
use blcks_file_data::rotation_marker;
use blcks_module::{BoxError, ControllerDataDirectory, Progress};
use blcks_module_cluster::storage;
use blcks_module_grocery::GroceryStorage;
use blcks_object_data::{RotationError, RotationReport};
use blcks_raft::Storage;

/// Opens the state of the node. Fails if the rotation of the secret was interrupted, because then the
/// files need different secrets.
pub(crate) fn open_storage(
    directory: &ControllerDataDirectory,
    key: &StorageKey,
) -> Result<Storage, BoxError> {
    let storage = storage::open(directory, key);
    // Explains why it could not be opened, and is only reliable while the database is locked.
    if rotation_marker::exists(&directory.rotation_marker())? {
        return Err(
            "the rotation of the secret is not finished, run `blcks rotate-secret` again \
                    with the same secrets"
                .into(),
        );
    }
    storage
}

/// The node has to be stopped.
pub(crate) async fn rotate_secret(
    directory: &ControllerDataDirectory,
    old: &StorageKey,
    new: &StorageKey,
    progress: Progress,
) -> Result<RotationReport, BoxError> {
    if !storage::exists(directory)? {
        return Err("it does not contain the state of a node".into());
    }
    // Everything is opened first, so that nothing is changed if a secret is wrong, or if the node
    // is running. It also prevents that the node is started now.
    let keys = [old.clone(), new.clone()];
    let storage = storage::open_with(directory, &keys)?;
    // Also if this node does not have the lists anymore, because it can get them back.
    let grocery = if GroceryStorage::exists(directory)? {
        let grocery = GroceryStorage::open(directory, &keys)?;
        grocery.start(progress.clone()).await?;
        Some(grocery)
    } else {
        None
    };

    rotation_marker::create(&directory.rotation_marker())?;

    let result = match &grocery {
        Some(grocery) => grocery.change_storage_key(old, new, progress).await,
        None => Ok(RotationReport::default()),
    };
    if let Err(RotationError::Interrupted(error)) = result {
        return Err(RotationError::Interrupted(error).into());
    }
    (storage.change_storage_key(&[new.clone(), old.clone()])).await?;

    // Damaged objects do not prevent this, because the rotation can do nothing about them.
    rotation_marker::remove(&directory.rotation_marker())?;
    Ok(result?)
}

/// What the user has to know at the end, and whether everything worked.
pub(crate) fn explain(
    directory: &Path,
    result: Result<RotationReport, BoxError>,
) -> (bool, String) {
    const NEXT: &str = "use the value of `new_cluster_secret` for `cluster_secret` in the config file now, \
                        and remove `new_cluster_secret`";
    match result {
        Ok(RotationReport { changed, unchanged }) => {
            let done =
                format!("ok, {changed} objects changed, {unchanged} already used the new secret");
            (true, format!("{done}\n{NEXT}"))
        }
        Err(error) => {
            let mut text = format!("not ok, {}: {error}", directory.display());
            // Otherwise the node would be started with the old secret, or this again and again.
            if let Some(RotationError::Damaged(_)) = error.downcast_ref() {
                text = format!("{text}\neverything else uses the new secret: {NEXT}");
            }
            (false, text)
        }
    }
}

#[cfg(test)]
mod tests {
    use std::fs;
    use std::future::poll_fn;
    use std::path::{Path, PathBuf};
    use std::pin::pin;

    use blcks_encryption::Secret;
    use blcks_module::ModuleId;
    use blcks_module_grocery::GroceryModule;
    use blcks_object_data::{FilesystemObjectStorage, ObjectStorage};
    use tempfile::TempDir;
    use uuid::Uuid;

    use super::*;

    fn key(secret: &str) -> StorageKey {
        StorageKey::derive(&Secret::new(secret.repeat(2)).unwrap())
    }

    fn old() -> StorageKey {
        key("0123456789abcdef")
    }

    fn new() -> StorageKey {
        key("fedcba9876543210")
    }

    fn other() -> StorageKey {
        key("0123456789ABCDEF")
    }

    /// The photos of the grocery lists are the only objects.
    fn photos(directory: &TempDir) -> PathBuf {
        let directory = ControllerDataDirectory::new(directory.path());
        directory.objects(GroceryModule::TYPE, ModuleId::DEFAULT, "photos")
    }

    async fn open_objects(
        directory: &TempDir,
        keys: &[StorageKey],
    ) -> Result<FilesystemObjectStorage, BoxError> {
        let objects = FilesystemObjectStorage::open_with(&photos(directory), keys)?;
        let (progress, _steps) = Progress::new();
        objects.start(progress).await?;
        Ok(objects)
    }

    const CLUSTER_ID: Uuid = Uuid::from_u128(1);
    const OBJECTS: usize = 3;

    async fn create(directory: &TempDir) {
        let storage =
            storage::open(&ControllerDataDirectory::new(directory.path()), &old()).unwrap();
        storage.set_cluster_id(CLUSTER_ID).await.unwrap();
        let objects = open_objects(directory, &[old()]).await.unwrap();
        for index in 0..OBJECTS {
            let key = index.to_string().parse().unwrap();
            objects.put_object(&key, &b"value"[..]).await.unwrap();
        }
        drop(objects);
        GroceryStorage::open(&ControllerDataDirectory::new(directory.path()), &[old()]).unwrap();
    }

    async fn assert_uses_only(directory: &TempDir, key: &StorageKey, not: &StorageKey) {
        assert!(storage::open(&ControllerDataDirectory::new(directory.path()), not).is_err());
        assert!(
            open_objects(directory, std::slice::from_ref(not))
                .await
                .is_err()
        );
        let data = ControllerDataDirectory::new(directory.path());
        assert!(GroceryStorage::open(&data, std::slice::from_ref(not)).is_err());
        GroceryStorage::open(&data, std::slice::from_ref(key)).unwrap();
        let storage = storage::open(&data, key).unwrap();
        assert_eq!(storage.cluster_id().await.unwrap(), Some(CLUSTER_ID));
        let objects = open_objects(directory, std::slice::from_ref(key))
            .await
            .unwrap();
        for index in 0..OBJECTS {
            let key = index.to_string().parse().unwrap();
            assert!(objects.get_object(&key).await.unwrap().is_some());
        }
    }

    fn content(path: &Path) -> Vec<(PathBuf, Vec<u8>)> {
        let mut content = Vec::new();
        for entry in fs::read_dir(path).unwrap() {
            let path = entry.unwrap().path();
            if path.is_dir() {
                content.extend(self::content(&path));
            } else {
                content.push((path.clone(), fs::read(path).unwrap()));
            }
        }
        content.sort();
        content
    }

    async fn rotate(directory: &TempDir) -> Result<RotationReport, BoxError> {
        rotate_from(directory, &old()).await
    }

    async fn rotate_from(
        directory: &TempDir,
        old: &StorageKey,
    ) -> Result<RotationReport, BoxError> {
        let (progress, _steps) = Progress::new();
        rotate_secret(
            &ControllerDataDirectory::new(directory.path()),
            old,
            &new(),
            progress,
        )
        .await
    }

    #[tokio::test]
    async fn changes_the_secret_of_everything() {
        let directory = TempDir::new().unwrap();
        create(&directory).await;
        let (progress, steps) = Progress::new();
        let report = rotate_secret(
            &ControllerDataDirectory::new(directory.path()),
            &old(),
            &new(),
            progress,
        )
        .await
        .unwrap();
        assert_eq!(report.changed, OBJECTS);
        let step = steps.borrow().clone();
        assert_eq!((step.done, step.total), (OBJECTS, Some(OBJECTS)));
        assert_uses_only(&directory, &new(), &old()).await;

        // Nothing is left to do.
        let report = rotate(&directory).await.unwrap();
        assert_eq!((report.changed, report.unchanged), (0, OBJECTS));
        assert_uses_only(&directory, &new(), &old()).await;
    }

    #[tokio::test]
    async fn works_without_objects() {
        let directory = TempDir::new().unwrap();
        drop(storage::open(&ControllerDataDirectory::new(directory.path()), &old()).unwrap());
        rotate(&directory).await.unwrap();
        storage::open(&ControllerDataDirectory::new(directory.path()), &new()).unwrap();
        assert_eq!(fs::read_dir(directory.path()).unwrap().count(), 1);

        let empty = TempDir::new().unwrap();
        rotate(&empty).await.unwrap_err();
        assert_eq!(fs::read_dir(empty.path()).unwrap().count(), 0);
    }

    #[tokio::test]
    async fn continues_after_every_step() {
        // The number of objects that were changed, and whether the database was.
        for (objects, database) in [(0, false), (1, false), (OBJECTS, false), (OBJECTS, true)] {
            let directory = TempDir::new().unwrap();
            create(&directory).await;
            let keys = [old(), new()];
            // As if it was interrupted: some objects are the same as before.
            let before = content(&photos(&directory).join("content"));
            {
                let storage = open_objects(&directory, &keys).await.unwrap();
                let (progress, _steps) = Progress::new();
                storage.rotate_storage_key(&new(), progress).await.unwrap();
            }
            let metas = before
                .iter()
                .filter(|(path, _)| path.extension().unwrap() == "meta");
            for (path, content) in metas.skip(objects) {
                fs::write(path, content).unwrap();
            }
            if database {
                let directory = ControllerDataDirectory::new(directory.path());
                let storage = storage::open_with(&directory, &keys).unwrap();
                storage.change_storage_key(&[new(), old()]).await.unwrap();
            }
            rotation_marker::create(
                &ControllerDataDirectory::new(directory.path()).rotation_marker(),
            )
            .unwrap();

            for key in keys {
                let error = open_storage(&ControllerDataDirectory::new(directory.path()), &key)
                    .err()
                    .unwrap();
                assert!(error.to_string().contains("not finished"), "{error}");
            }
            let report = rotate(&directory).await.unwrap();
            assert_eq!(report.unchanged, objects);
            assert_eq!(report.changed, OBJECTS - objects);
            assert_uses_only(&directory, &new(), &old()).await;
        }
    }

    #[tokio::test]
    async fn can_be_stopped_and_continued() {
        // Before anything is changed
        let directory = TempDir::new().unwrap();
        create(&directory).await;
        let (progress, steps) = Progress::new();
        drop(steps);
        let error = rotate_secret(
            &ControllerDataDirectory::new(directory.path()),
            &old(),
            &new(),
            progress,
        )
        .await;
        assert!(error.unwrap_err().to_string().contains("stopped"));
        assert_uses_only(&directory, &old(), &new()).await;

        // While the objects are changed
        let objects = open_objects(&directory, &[old()]).await.unwrap();
        let new_key = new();
        let (progress, mut steps) = Progress::new();
        let stop = async move {
            steps.wait_for(|step| step.done >= 1).await.unwrap();
        };
        let (result, ()) = tokio::join!(objects.rotate_storage_key(&new_key, progress), stop);
        if let Err(error) = result {
            assert!(matches!(error, RotationError::Interrupted(_)), "{error}");
        }
        for index in 0..OBJECTS {
            let key = index.to_string().parse().unwrap();
            assert!(objects.get_object(&key).await.unwrap().is_some());
        }
        drop(objects);
        let report = rotate(&directory).await.unwrap();
        assert!(report.unchanged >= 1);
        assert_eq!(report.changed + report.unchanged, OBJECTS);
        assert_uses_only(&directory, &new(), &old()).await;
    }

    #[tokio::test]
    async fn marks_that_it_is_not_finished() {
        let directory = TempDir::new().unwrap();
        create(&directory).await;
        let data = ControllerDataDirectory::new(directory.path());
        let marker = data.rotation_marker();
        let (old, new) = (old(), new());
        let (progress, steps) = Progress::new();
        let mut rotation = pin!(rotate_secret(&data, &old, &new, progress));
        let mut checked = false;
        let result = poll_fn(|context| {
            let result = rotation.as_mut().poll(context);
            // The database follows after the objects.
            if result.is_pending() && steps.borrow().done == OBJECTS {
                assert!(rotation_marker::exists(&marker).unwrap());
                checked = true;
            }
            result
        });
        result.await.unwrap();
        assert!(checked && !rotation_marker::exists(&marker).unwrap());
    }

    #[tokio::test]
    async fn changes_nothing_with_a_wrong_secret_or_if_the_node_is_running() {
        let directory = TempDir::new().unwrap();
        create(&directory).await;
        let before = content(directory.path());
        let error = rotate_from(&directory, &other()).await.unwrap_err();
        assert!(error.to_string().contains("different secret"), "{error}");
        // The database can be changed by opening it, but the marker must not exist.
        assert_eq!(content(directory.path()).len(), before.len());
        assert_uses_only(&directory, &old(), &new()).await;

        let _node = storage::open(&ControllerDataDirectory::new(directory.path()), &old()).unwrap();
        let error = rotate(&directory).await.unwrap_err();
        assert!(error.to_string().contains("another process"), "{error}");
        assert!(
            !rotation_marker::exists(
                &ControllerDataDirectory::new(directory.path()).rotation_marker()
            )
            .unwrap()
        );
    }

    #[tokio::test]
    async fn reports_damaged_objects_and_changes_all_others() {
        let directory = TempDir::new().unwrap();
        create(&directory).await;
        let (damaged, _) = content(directory.path())
            .into_iter()
            .find(|(path, _)| path.extension().is_some_and(|e| e == "meta"))
            .unwrap();
        fs::write(&damaged, "damaged").unwrap();

        let (worked, error) = explain(directory.path(), rotate(&directory).await);
        assert!(!worked && error.contains("for `cluster_secret`"), "{error}");
        let name = damaged.file_name().unwrap().to_str().unwrap();
        assert!(error.contains(name), "{error}");
        assert_eq!(fs::read(&damaged).unwrap(), b"damaged");
        storage::open(&ControllerDataDirectory::new(directory.path()), &new()).unwrap();
        let data = ControllerDataDirectory::new(directory.path());
        GroceryStorage::open(&data, &[new()]).unwrap();
        let objects = open_objects(&directory, &[new()]).await.unwrap();
        let mut readable = 0;
        for index in 0..OBJECTS {
            let key = index.to_string().parse().unwrap();
            readable += usize::from(objects.get_object(&key).await.is_ok());
        }
        assert_eq!(readable, OBJECTS - 1);
    }
}
