use std::fs;
use std::os::unix::fs::PermissionsExt;
use std::pin::Pin;
use std::task::{Context, Poll};
use std::time::Duration;

use blcks_core::storage::private_files::TEMPORARY;
use blcks_encryption::Secret;
use blcks_module::Step;
use tempfile::TempDir;
use tokio::io::{AsyncReadExt, ReadBuf};

use super::*;

const DATA: &str = "data";
const META: &str = "meta";

const KEY: &str = "a/key/that/must/not/be/readable";
const VALUE: &[u8] = b"a-value-that-must-not-be-readable";

fn storage_key(secret: &str) -> StorageKey {
    StorageKey::derive(&Secret::new(secret.repeat(2)).unwrap())
}

fn try_open(directory: &TempDir) -> Result<FilesystemObjectStorage, BoxError> {
    try_open_with(directory, &storage_key("0123456789abcdef"))
}

fn try_open_with(
    directory: &TempDir,
    key: &StorageKey,
) -> Result<FilesystemObjectStorage, BoxError> {
    let storage = FilesystemObjectStorage::open(directory.path(), key)?;
    let (progress, _steps) = Progress::new();
    storage.0.start(&progress)?;
    Ok(storage)
}

fn open(directory: &TempDir) -> FilesystemObjectStorage {
    try_open(directory).unwrap()
}

fn error_of(result: Result<FilesystemObjectStorage, BoxError>) -> String {
    result.err().expect("it can be opened").to_string()
}

fn key(key: &str) -> ObjectKey {
    key.parse().unwrap()
}

async fn put(storage: &impl ObjectStorage, name: &str, content: &[u8]) -> ObjectMetadata {
    storage.put_object(&key(name), content).await.unwrap()
}

async fn get(storage: &impl ObjectStorage, name: &str) -> io::Result<Option<Vec<u8>>> {
    let Some(mut object) = storage.get_object(&key(name)).await? else {
        return Ok(None);
    };
    let mut content = Vec::new();
    object.content.read_to_end(&mut content).await?;
    assert_eq!(object.metadata.size, content.len() as u64);
    Ok(Some(content))
}

async fn path(storage: &FilesystemObjectStorage, name: &str, extension: &str) -> PathBuf {
    let entry = storage.find(&key(name)).await.unwrap().unwrap();
    let content = storage.0.index_path.with_file_name("content");
    content.join(format!("{}.{extension}", entry.id))
}

async fn list(storage: &impl ObjectStorage) -> Vec<ObjectMetadata> {
    let list = storage.list_objects("", None, usize::MAX).await.unwrap();
    assert!(!list.is_truncated);
    list.objects
}

/// Replaces the files in a directory.
fn remove_index(directory: &TempDir) {
    EncryptedDatabase::remove(&directory.path().join("index.db")).unwrap();
}

fn is_index_file(path: &Path) -> bool {
    ["index.db", "index.key"]
        .iter()
        .any(|name| path.ends_with(name))
}

fn restore(path: &Path, content: &[(PathBuf, Vec<u8>)]) {
    for file in files(path) {
        fs::remove_file(file).unwrap();
    }
    for (file, content) in content {
        fs::write(file, content).unwrap();
    }
}

fn backup(path: &Path) -> Vec<(PathBuf, Vec<u8>)> {
    let content = |file: PathBuf| (file.clone(), fs::read(file).unwrap());
    files(path).into_iter().map(content).collect()
}

fn files(path: &Path) -> Vec<PathBuf> {
    let entries = fs::read_dir(path).unwrap().map(|e| e.unwrap().path());
    entries
        .flat_map(|p| if p.is_dir() { files(&p) } else { vec![p] })
        .collect()
}

#[test]
fn limits_the_length_of_keys() {
    assert!("".parse::<ObjectKey>().is_err());
    assert!("a".repeat(1024).parse::<ObjectKey>().is_ok());
    assert!("a".repeat(1025).parse::<ObjectKey>().is_err());
}

#[tokio::test]
async fn returns_what_was_stored() {
    let directory = TempDir::new().unwrap();
    let storage = open(&directory);
    for length in [0, 1, 200_000] {
        let content: Vec<u8> = (0..length).map(|_| fastrand::u8(..)).collect();
        let info = put(&storage, KEY, &content).await;
        assert_eq!(info.size, length as u64);
        assert_eq!(storage.head_object(&key(KEY)).await.unwrap(), Some(info));
        assert!(get(&storage, KEY).await.unwrap() == Some(content));
        assert_eq!(files(&directory.path().join("content")).len(), 2);
    }

    put(&storage, "../../outside", VALUE).await;
    drop(storage);
    let storage = open(&directory);
    let content = get(&storage, "../../outside").await.unwrap();
    assert_eq!(content.as_deref(), Some(VALUE));
}

#[tokio::test]
async fn deletes_objects() {
    let directory = TempDir::new().unwrap();
    let storage = open(&directory);
    put(&storage, KEY, VALUE).await;
    put(&storage, "other", VALUE).await;
    for _ in 0..2 {
        storage.delete_object(&key(KEY)).await.unwrap();
    }
    assert_eq!(get(&storage, KEY).await.unwrap(), None);
    assert_eq!(storage.head_object(&key(KEY)).await.unwrap(), None);
    assert_eq!(get(&storage, "other").await.unwrap().unwrap(), VALUE);
    assert_eq!(files(&directory.path().join("content")).len(), 2);
}

#[tokio::test]
async fn lists_objects_in_pages() {
    let directory = TempDir::new().unwrap();
    let storage = open(&directory);
    for name in ["b/2", "a", "b/ä", "b/1", "b", "c/1", "b/3"] {
        put(&storage, name, VALUE).await;
    }
    let list = async |prefix: &str, start_after: Option<&str>, limit| {
        let start_after = start_after.map(key);
        let list = storage
            .list_objects(prefix, start_after.as_ref(), limit)
            .await
            .unwrap();
        let keys: Vec<_> = list.objects.iter().map(|o| o.key.to_string()).collect();
        (keys.join(" "), list.is_truncated)
    };
    let expect = |keys: &str, is_truncated| (keys.to_string(), is_truncated);

    assert_eq!(
        list("", None, 100).await,
        expect("a b b/1 b/2 b/3 b/ä c/1", false)
    );
    assert_eq!(list("b/", None, 2).await, expect("b/1 b/2", true));
    assert_eq!(list("b/", Some("b/2"), 2).await, expect("b/3 b/ä", false));
    assert_eq!(list("b/", Some("a"), 1).await, expect("b/1", true));
    assert_eq!(list("b/", Some("c"), 1).await, expect("", false));
    assert_eq!(list("missing", None, 1).await, expect("", false));
}

#[tokio::test]
async fn data_2_stores_only_encrypted_objects() {
    let directory = TempDir::new().unwrap();
    let storage = open(&directory);
    put(&storage, KEY, VALUE).await;
    put(&storage, "other", VALUE).await;

    let files = files(directory.path());
    assert_eq!(files.len(), 7, "{files:?}");
    for file in &files {
        let content = fs::read(file).unwrap();
        for text in [KEY.as_bytes(), VALUE] {
            assert!(!content.windows(text.len()).any(|w| w == text));
        }
        let mode = fs::metadata(file).unwrap().permissions().mode();
        assert_eq!(mode & 0o777, 0o600);
    }

    // Nothing tells what kind of file it is.
    let metas = [KEY, "other"].map(|name| path(&storage, name, META));
    let [first, second] = metas.map(|path| async { fs::read(path.await).unwrap() });
    let (first, second) = (first.await, second.await);
    let equal = first.iter().zip(&second).filter(|(a, b)| a == b).count();
    assert!(equal < first.len() / 8, "{equal} of {} bytes", first.len());
}

/// A stream that fails right away.
struct Failing;

impl AsyncRead for Failing {
    fn poll_read(
        self: Pin<&mut Self>,
        _: &mut Context<'_>,
        _: &mut ReadBuf<'_>,
    ) -> Poll<io::Result<()>> {
        Poll::Ready(Err(io::Error::other("failed")))
    }
}

#[tokio::test]
async fn keeps_the_existing_object_if_a_write_fails_or_is_cancelled() {
    let directory = TempDir::new().unwrap();
    let storage = open(&directory);
    put(&storage, KEY, VALUE).await;

    let start = vec![1; 200_000];
    let key = key(KEY);
    let failing = storage.put_object(&key, start.as_slice().chain(Failing));
    failing.await.unwrap_err();

    let (_writer, endless) = tokio::io::duplex(1);
    let endless = storage.put_object(&key, start.as_slice().chain(endless));
    tokio::time::timeout(Duration::from_millis(200), endless)
        .await
        .unwrap_err();

    assert_eq!(get(&storage, KEY).await.unwrap().unwrap(), VALUE);
    assert_eq!(files(&directory.path().join("content")).len(), 2);
}

#[tokio::test]
async fn content_can_be_read_after_the_object_was_deleted() {
    let directory = TempDir::new().unwrap();
    let storage = open(&directory);
    put(&storage, KEY, VALUE).await;
    let mut object = storage.get_object(&key(KEY)).await.unwrap().unwrap();
    put(&storage, KEY, b"new").await;
    storage.delete_object(&key(KEY)).await.unwrap();
    let mut content = Vec::new();
    object.content.read_to_end(&mut content).await.unwrap();
    assert_eq!(content, VALUE);
}

#[tokio::test(flavor = "multi_thread")]
async fn objects_can_be_read_while_they_are_replaced() {
    let directory = TempDir::new().unwrap();
    let storage = Arc::new(open(&directory));
    put(&*storage, KEY, VALUE).await;
    let writer = storage.clone();
    let write = tokio::spawn(async move {
        for _ in 0..50 {
            put(&*writer, KEY, VALUE).await;
        }
    });
    while !write.is_finished() {
        assert_eq!(get(&*storage, KEY).await.unwrap().unwrap(), VALUE);
    }
    write.await.unwrap();
    assert_eq!(files(&directory.path().join("content")).len(), 2);
}

#[tokio::test]
async fn reports_modified_and_missing_content() {
    let directory = TempDir::new().unwrap();
    let storage = open(&directory);
    put(&storage, "other", VALUE).await;
    put(&storage, KEY, VALUE).await;
    let path_of_key = path(&storage, KEY, DATA).await;
    let original = fs::read(&path_of_key).unwrap();
    let other = path(&storage, "other", DATA).await;
    fs::copy(other, &path_of_key).unwrap();
    assert!(get(&storage, KEY).await.is_err());
    fs::remove_file(&path_of_key).unwrap();
    assert!(get(&storage, KEY).await.is_err());
    fs::write(&path_of_key, original).unwrap();
    assert_eq!(get(&storage, KEY).await.unwrap().unwrap(), VALUE);
}

#[tokio::test]
async fn detects_modified_metadata() {
    let directory = TempDir::new().unwrap();
    let storage = open(&directory);
    put(&storage, "other", VALUE).await;
    put(&storage, KEY, VALUE).await;
    let path_of_key = path(&storage, KEY, META).await;
    let original = fs::read(&path_of_key).unwrap();
    let other = fs::read(path(&storage, "other", META).await).unwrap();
    for (index, file) in [other, vec![]].into_iter().enumerate() {
        fs::write(&path_of_key, file).unwrap();
        let result = get(&storage, KEY).await;
        assert!(result.is_err(), "modification {index} was not detected");
    }

    // The other object still works without an index, and the damaged one is kept.
    drop(storage);
    remove_index(&directory);
    for _ in 0..2 {
        let storage = open(&directory);
        assert_eq!(get(&storage, "other").await.unwrap().unwrap(), VALUE);
        assert_eq!(get(&storage, KEY).await.unwrap(), None);
        assert_eq!(files(&directory.path().join("content")).len(), 4);
    }
    fs::write(&path_of_key, original).unwrap();
    assert_eq!(get(&open(&directory), KEY).await.unwrap().unwrap(), VALUE);
}

#[tokio::test]
async fn keeps_the_content_if_the_metadata_is_lost() {
    let directory = TempDir::new().unwrap();
    let storage = open(&directory);
    put(&storage, KEY, VALUE).await;
    let meta = path(&storage, KEY, META).await;
    drop(storage);
    let content = fs::read(&meta).unwrap();
    fs::remove_file(&meta).unwrap();
    for _ in 0..2 {
        assert!(get(&open(&directory), KEY).await.is_err());
    }
    fs::write(&meta, content).unwrap();
    assert_eq!(get(&open(&directory), KEY).await.unwrap().unwrap(), VALUE);
}

#[tokio::test]
async fn an_index_of_another_version_is_generated_again() {
    let directory = TempDir::new().unwrap();
    let storage = open(&directory);
    put(&storage, KEY, VALUE).await;
    let expected = list(&storage).await;
    drop(storage);
    remove_index(&directory);
    let other = blcks_database_sqlite::Migration {
        name: "V1__other",
        sql: "CREATE TABLE other (id INTEGER) STRICT;",
    };
    let path = directory.path().join("index.db");
    let key = storage_key("0123456789abcdef");
    drop(EncryptedDatabase::open(&path, &[key], &[other]).unwrap());
    let storage = open(&directory);
    assert_eq!(list(&storage).await, expected);
    assert_eq!(get(&storage, KEY).await.unwrap().unwrap(), VALUE);
}

#[tokio::test]
async fn a_lost_object_is_not_forgotten() {
    let directory = TempDir::new().unwrap();
    let storage = open(&directory);
    put(&storage, KEY, VALUE).await;
    let expected = list(&storage).await;
    drop(storage);
    let content_directory = directory.path().join("content");
    let content = backup(&content_directory);
    restore(&content_directory, &[]);
    for _ in 0..2 {
        let storage = open(&directory);
        assert_eq!(list(&storage).await, expected);
        let error = get(&storage, KEY).await.unwrap_err().to_string();
        assert!(error.contains("missing"), "{error}");
    }
    restore(&content_directory, &content);
    assert_eq!(get(&open(&directory), KEY).await.unwrap().unwrap(), VALUE);

    restore(&content_directory, &[]);
    let storage = open(&directory);
    storage.delete_object(&key(KEY)).await.unwrap();
    assert!(get(&storage, KEY).await.unwrap().is_none());
    put(&storage, KEY, VALUE).await;
    assert_eq!(get(&storage, KEY).await.unwrap().unwrap(), VALUE);
}

#[tokio::test]
async fn only_opens_objects_with_the_right_secret() {
    let directory = TempDir::new().unwrap();
    let objects = directory.path();
    let storage = open(&directory);
    put(&storage, KEY, VALUE).await;
    assert!(error_of(try_open(&directory)).contains("another process"));
    drop(storage);

    let before = backup(objects);
    for has_index in [true, false] {
        let other = storage_key("fedcba9876543210X");
        let other = try_open_with(&directory, &other);
        assert!(error_of(other).contains("different secret"));
        let expected = if has_index { 4 } else { 2 };
        let after = backup(objects);
        assert_eq!(after.len(), expected);
        assert!(after.iter().all(|file| before.contains(file)));
        remove_index(&directory);
    }
    assert_eq!(get(&open(&directory), KEY).await.unwrap().unwrap(), VALUE);
}

#[tokio::test]
async fn generates_a_missing_or_damaged_index_again() {
    const PAGE: usize = 4096;
    let directory = TempDir::new().unwrap();
    let storage = open(&directory);
    for name in ["a", "b/1", "b/2"] {
        put(&storage, name, name.as_bytes()).await;
    }
    put(&storage, "a", VALUE).await;
    let expected = list(&storage).await;
    drop(storage);
    let index = directory.path().join("index.db");
    let original = fs::read(&index).unwrap();

    let mut damaged = vec![None, Some(vec![]), Some(b"something else".to_vec())];
    let unencrypted = directory.path().join("unencrypted.db");
    let connection = rusqlite::Connection::open(&unencrypted).unwrap();
    connection.execute_batch("CREATE TABLE x (y);").unwrap();
    drop(connection);
    damaged.push(Some(fs::read(&unencrypted).unwrap()));
    for start in (0..original.len()).step_by(PAGE) {
        let page = start..start + PAGE;
        let mut changed = original.clone();
        changed[page.clone()].iter_mut().for_each(|byte| *byte ^= 1);
        let mut zeroed = original.clone();
        zeroed[page].fill(0);
        damaged.extend([changed, zeroed, original[..start].to_vec()].map(Some));
    }
    let index_key = index.with_extension("key");
    let original_key = fs::read(&index_key).unwrap();
    for (case, damaged) in damaged.into_iter().enumerate() {
        fs::write(&index_key, &original_key).unwrap();
        match damaged {
            Some(damaged) => fs::write(&index, damaged).unwrap(),
            None => fs::remove_file(&index).unwrap(),
        }
        let storage = try_open(&directory).unwrap_or_else(|e| panic!("case {case}: {e}"));
        assert_eq!(list(&storage).await, expected, "case {case}");
        assert_eq!(get(&storage, "a").await.unwrap().unwrap(), VALUE);
        put(&storage, "new", VALUE).await;
        storage.delete_object(&key("new")).await.unwrap();
    }

    // Without its key, the index is of no use.
    for damaged in [None, Some("damaged")] {
        fs::remove_file(&index_key).unwrap();
        if let Some(damaged) = damaged {
            fs::write(&index_key, damaged).unwrap();
        }
        assert_eq!(list(&open(&directory)).await, expected);
    }
}

#[tokio::test]
async fn recovers_from_a_crash_at_any_point() {
    let directory = TempDir::new().unwrap();
    let objects = directory.path();
    let is_index = |file: &(PathBuf, Vec<u8>)| is_index_file(&file.0);
    let extension = |file: &(PathBuf, Vec<u8>), e: &str| file.0.extension().unwrap() == e;

    put(&open(&directory), KEY, b"old").await;
    let old = backup(objects);
    put(&open(&directory), KEY, b"new").await;
    let new = backup(objects);
    open(&directory).delete_object(&key(KEY)).await.unwrap();
    let deleted = backup(objects);

    let only = |files: &[(PathBuf, Vec<u8>)], e: &str| -> Vec<_> {
        files.iter().filter(|f| extension(f, e)).cloned().collect()
    };
    let index = |files: &[(PathBuf, Vec<u8>)]| -> Vec<_> {
        files.iter().filter(|f| is_index(f)).cloned().collect()
    };
    let mut temporary = only(&new, META);
    temporary[0].0.set_extension(TEMPORARY);
    temporary[0].1.truncate(10);
    let (old_data, old_meta) = (only(&old, DATA), only(&old, META));
    let (new_data, new_meta) = (only(&new, DATA), only(&new, META));

    let cases = [
        // Put: content, temporary metadata, metadata, index, old metadata deleted
        (
            vec![
                index(&old),
                old_data.clone(),
                old_meta.clone(),
                new_data.clone(),
            ],
            Some("old"),
        ),
        (
            vec![
                index(&old),
                old_data.clone(),
                old_meta.clone(),
                new_data.clone(),
                temporary,
            ],
            Some("old"),
        ),
        (
            vec![
                index(&old),
                old_data.clone(),
                old_meta.clone(),
                new_data.clone(),
                new_meta.clone(),
            ],
            Some("new"),
        ),
        (
            vec![
                index(&new),
                old_data.clone(),
                old_meta.clone(),
                new_data.clone(),
                new_meta.clone(),
            ],
            Some("new"),
        ),
        // The same without an index
        (
            vec![
                old_data.clone(),
                old_meta,
                new_data.clone(),
                new_meta.clone(),
            ],
            Some("new"),
        ),
        (
            vec![index(&new), old_data, new_data.clone(), new_meta.clone()],
            Some("new"),
        ),
        // Delete: index, metadata. It was not confirmed yet, so the object can still exist.
        (
            vec![index(&deleted), new_data.clone(), new_meta],
            Some("new"),
        ),
        (vec![index(&deleted), new_data], None),
    ];
    for (case, (content, expected)) in cases.into_iter().enumerate() {
        restore(objects, &content.concat());
        for _ in 0..2 {
            let storage = open(&directory);
            let content = get(&storage, KEY).await.unwrap();
            let expected = expected.map(|text| text.as_bytes().to_vec());
            assert_eq!(content, expected, "case {case}");
            let count = files(&directory.path().join("content")).len();
            assert_eq!(count, expected.map_or(0, |_| 2), "case {case}");
        }
    }
}

fn new_key() -> StorageKey {
    storage_key("fedcba9876543210")
}

#[tokio::test]
async fn rotates_the_key_without_changing_the_content() {
    let directory = TempDir::new().unwrap();
    let objects = directory.path();
    let storage = open(&directory);
    for name in ["a", "b", "c"] {
        put(&storage, name, VALUE).await;
    }
    let data = |files: Vec<(PathBuf, Vec<u8>)>| {
        let mut files: Vec<_> = files
            .into_iter()
            .filter(|(path, _)| path.extension().unwrap() == DATA)
            .collect();
        files.sort();
        files
    };
    let before = data(backup(objects));
    let (progress, steps) = Progress::new();
    let report = storage
        .rotate_storage_key(&new_key(), progress)
        .await
        .unwrap();
    assert_eq!((report.changed, report.unchanged), (3, 0));
    let step = steps.borrow().clone();
    assert_eq!((step.done, step.total), (3, Some(3)));
    assert!(data(backup(objects)) == before);
    assert_eq!(get(&storage, "a").await.unwrap().unwrap(), VALUE);
    drop(storage);

    assert!(error_of(try_open(&directory)).contains("different secret"));
    let expect_all = async |has_index: bool| {
        assert_eq!(objects.join("index.db").exists(), has_index);
        let storage = try_open_with(&directory, &new_key()).unwrap();
        assert_eq!(list(&storage).await.len(), 3);
        for name in ["a", "b", "c"] {
            assert_eq!(get(&storage, name).await.unwrap().unwrap(), VALUE);
        }
    };
    expect_all(true).await;
    remove_index(&directory);
    expect_all(false).await;
}

#[tokio::test(flavor = "multi_thread")]
async fn objects_can_be_used_during_a_rotation() {
    let directory = TempDir::new().unwrap();
    let storage = Arc::new(open(&directory));
    for index in 0..30 {
        put(&*storage, &index.to_string(), VALUE).await;
    }
    let rotating = storage.clone();
    let rotation = tokio::spawn(async move {
        let (progress, _steps) = Progress::new();
        rotating
            .rotate_storage_key(&new_key(), progress)
            .await
            .unwrap()
    });
    let mut index = 0;
    while !rotation.is_finished() {
        let name = (index % 30).to_string();
        assert_eq!(get(&*storage, &name).await.unwrap().unwrap(), VALUE);
        if index % 3 == 0 {
            put(&*storage, &name, VALUE).await;
        }
        index += 1;
    }
    rotation.await.unwrap();
    put(&*storage, "after", VALUE).await;
    drop(storage);

    let storage = try_open_with(&directory, &new_key()).unwrap();
    let objects = list(&storage).await;
    assert_eq!(objects.len(), 31);
    for object in objects {
        assert_eq!(
            get(&storage, object.key.as_str()).await.unwrap().unwrap(),
            VALUE
        );
    }
}

#[tokio::test]
async fn deleted_objects_do_not_come_back() {
    for (new, delete_again) in [
        (None, true),
        (Some(&b"new"[..]), true),
        (Some(b"new"), false),
    ] {
        let directory = TempDir::new().unwrap();
        let storage = open(&directory);
        put(&storage, KEY, b"first").await;
        put(&storage, KEY, b"old").await;

        let content = &directory.path().join("content");
        let set_mode = |mode| fs::set_permissions(content, fs::Permissions::from_mode(mode));
        set_mode(0o500).unwrap();
        for _ in 0..2 {
            storage.delete_object(&key(KEY)).await.unwrap_err();
        }
        // As if the deletion fails again.
        let left = backup(content);
        set_mode(0o700).unwrap();
        if delete_again {
            storage.delete_object(&key(KEY)).await.unwrap();
            assert_eq!(files(content).len(), 0);
        }
        if let Some(new) = new {
            put(&storage, KEY, new).await;
            assert_eq!(files(content).len(), 2);
            for (path, content) in left {
                fs::write(path, content).unwrap();
            }
        }
        drop(storage);
        for _ in 0..2 {
            let storage = open(&directory);
            assert_eq!(get(&storage, KEY).await.unwrap().as_deref(), new);
            let count = files(&directory.path().join("content")).len();
            assert_eq!(count, new.map_or(0, |_| 2));
        }
    }
}

/// Replaces a file by something that can not be deleted like one.
fn make_undeletable(path: &Path) {
    fs::remove_file(path).unwrap();
    fs::create_dir(path).unwrap();
}

#[tokio::test]
async fn a_file_that_can_not_be_deleted_affects_only_its_object() {
    let directory = TempDir::new().unwrap();
    let storage = open(&directory);
    for name in [KEY, "other"] {
        put(&storage, name, VALUE).await;
    }
    make_undeletable(&path(&storage, KEY, DATA).await);
    for _ in 0..2 {
        storage.delete_object(&key(KEY)).await.unwrap_err();
    }
    storage.delete_object(&key("other")).await.unwrap();
    storage.delete_object(&key("missing")).await.unwrap();
    put(&storage, KEY, b"new").await;
    drop(storage);
    for _ in 0..2 {
        let storage = open(&directory);
        assert_eq!(get(&storage, KEY).await.unwrap().unwrap(), b"new");
        assert_eq!(get(&storage, "other").await.unwrap(), None);
    }
}

#[tokio::test]
async fn an_outdated_object_that_can_not_be_deleted_is_not_forgotten() {
    let directory = TempDir::new().unwrap();
    let storage = open(&directory);
    put(&storage, KEY, b"old").await;
    let data = path(&storage, KEY, DATA).await;
    let meta = path(&storage, KEY, META).await;
    let content = fs::read(&meta).unwrap();
    put(&storage, KEY, b"new").await;
    drop(storage);
    // As if the old one could not be deleted, also not by the next start.
    fs::create_dir(&data).unwrap();
    fs::write(&meta, content).unwrap();
    let storage = open(&directory);
    assert_eq!(get(&storage, KEY).await.unwrap().unwrap(), b"new");
    storage.delete_object(&key(KEY)).await.unwrap_err();
    fs::remove_dir(&data).unwrap();
    storage.delete_object(&key(KEY)).await.unwrap();
    drop(storage);
    assert_eq!(get(&open(&directory), KEY).await.unwrap(), None);
}

#[tokio::test]
async fn an_upload_can_not_begin_before_the_start_is_finished() {
    let directory = TempDir::new().unwrap();
    put(&open(&directory), KEY, VALUE).await;
    let key_of_storage = storage_key("0123456789abcdef");
    let storage = FilesystemObjectStorage::open(directory.path(), &key_of_storage).unwrap();
    // It does not wait for the content, otherwise the start would delete what is already there.
    let (_writer, endless) = tokio::io::duplex(1);
    let new = key("new");
    let upload = storage.put_object(&new, endless);
    let result = tokio::time::timeout(Duration::from_secs(5), upload).await;
    assert!(
        result
            .unwrap()
            .unwrap_err()
            .to_string()
            .contains("not started")
    );
    assert_eq!(files(&directory.path().join("content")).len(), 2);
}

#[tokio::test]
async fn an_object_without_content_does_not_replace_a_complete_one() {
    for has_index in [false, true] {
        let directory = TempDir::new().unwrap();
        let objects = directory.path();
        put(&open(&directory), KEY, b"old").await;
        let mut content = backup(objects);
        let storage = open(&directory);
        put(&storage, KEY, b"new").await;
        let meta = path(&storage, KEY, META).await;
        drop(storage);
        content.retain(|(path, _)| !is_index_file(path));
        content.push((meta.clone(), fs::read(meta).unwrap()));
        if has_index {
            let index = backup(objects).into_iter();
            content.extend(index.filter(|(path, _)| is_index_file(path)));
        }
        restore(objects, &content);
        for _ in 0..2 {
            let storage = open(&directory);
            assert_eq!(get(&storage, KEY).await.unwrap().unwrap(), b"old");
            assert_eq!(files(&directory.path().join("content")).len(), 3);
        }
        // The version of the incomplete one is taken into account.
        put(&open(&directory), KEY, b"newer").await;
        assert_eq!(
            get(&open(&directory), KEY).await.unwrap().unwrap(),
            b"newer"
        );
    }
}

#[tokio::test]
async fn does_not_trust_the_index() {
    for version in [1, 2, 9] {
        let directory = TempDir::new().unwrap();
        let storage = open(&directory);
        put(&storage, "a", b"content of a").await;
        put(&storage, "b", b"content of b").await;
        let mut entry = storage.find(&key("b")).await.unwrap().unwrap();
        entry.version = version;
        let changes = [("a", Some(entry)), ("b", None)];
        storage.0.index().unwrap().change(changes).unwrap();
        assert!(get(&storage, "a").await.is_err());
        drop(storage);

        drop(open(&directory));
        remove_index(&directory);
        let storage = open(&directory);
        assert_eq!(get(&storage, "a").await.unwrap().unwrap(), b"content of a");
        assert_eq!(get(&storage, "b").await.unwrap().unwrap(), b"content of b");
    }
}

#[tokio::test]
async fn a_stopped_start_is_continued_by_the_next_one() {
    const OBJECTS: usize = 20;
    let directory = TempDir::new().unwrap();
    let storage = open(&directory);
    for index in 0..OBJECTS {
        put(&storage, &index.to_string(), VALUE).await;
    }
    let expected = list(&storage).await;
    drop(storage);
    remove_index(&directory);
    let open_only = || {
        let key = storage_key("0123456789abcdef");
        FilesystemObjectStorage::open(directory.path(), &key).unwrap()
    };

    // Before it begins, and then somewhere between, if it is not finished already.
    for done in [None, Some(0), Some(1), Some(10)] {
        let storage = open_only();
        let (progress, mut steps) = Progress::new();
        let started = match done {
            None => {
                drop(steps);
                storage.start(progress).await
            }
            Some(done) => {
                let stop = async move {
                    let reached = |step: &Step| step.total.is_some() && step.done >= done;
                    let _ = steps.wait_for(reached).await;
                };
                tokio::join!(storage.start(progress), stop).0
            }
        };
        match started {
            Ok(()) => assert_eq!(list(&storage).await, expected),
            Err(error) => {
                assert!(error.to_string().contains("stopped"), "{error}");
                assert!(storage.list_objects("", None, 1).await.is_err());
            }
        }
        assert!(done.is_some() || storage.0.index.get().is_none());
    }

    let storage = open_only();
    let (progress, steps) = Progress::new();
    storage.start(progress).await.unwrap();
    assert_eq!(list(&storage).await, expected);
    assert!(!steps.borrow().name.is_empty());
    assert_eq!(files(&directory.path().join("content")).len(), 2 * OBJECTS);
}

#[tokio::test]
async fn has_to_be_started() {
    let directory = TempDir::new().unwrap();
    put(&open(&directory), KEY, VALUE).await;
    remove_index(&directory);

    let key_of_storage = storage_key("0123456789abcdef");
    let storage = FilesystemObjectStorage::open(directory.path(), &key_of_storage).unwrap();
    assert!(get(&storage, KEY).await.is_err());
    storage.put_object(&key("new"), VALUE).await.unwrap_err();
    storage.delete_object(&key(KEY)).await.unwrap_err();
    assert_eq!(files(directory.path()).len(), 2);

    // Has no further effect the second time.
    for _ in 0..2 {
        let (progress, _steps) = Progress::new();
        storage.start(progress).await.unwrap();
        assert_eq!(get(&storage, KEY).await.unwrap().unwrap(), VALUE);
        assert_eq!(list(&storage).await.len(), 1);
    }

    // The files stay locked until it is dropped.
    assert!(error_of(try_open(&directory)).contains("another process"));
    drop(storage);
    open(&directory);
}

#[tokio::test]
async fn an_empty_list_is_not_truncated() {
    let directory = TempDir::new().unwrap();
    let storage = open(&directory);
    put(&storage, KEY, VALUE).await;
    let list = storage.list_objects("", None, 0).await.unwrap();
    assert!(list.objects.is_empty() && !list.is_truncated);
}

#[test]
fn keeps_unknown_files() {
    let directory = TempDir::new().unwrap();
    open(&directory);
    let unknown = directory.path().join("content").join("unknown.data");
    fs::write(&unknown, "x").unwrap();
    open(&directory);
    assert!(unknown.exists());
}
