//! Makes the index and the files of all objects match, e.g. after a crash.

use std::collections::{BTreeMap, HashSet};
use std::io;

use blcks_file_data::{EncryptedFiles, FileKey, FoundFiles, Part};
use blcks_module::{BoxError, Progress};
use uuid::Uuid;

use super::index::{IndexEntry, ObjectIndex};
use super::metadata::StoredMetadata;
use super::storage::Changes;

const DELETING: &str = "deleting unused files";

pub(crate) fn read_metadata(
    files: &EncryptedFiles,
    id: Uuid,
) -> io::Result<(StoredMetadata, FileKey)> {
    let (metadata, key) = files.read_metadata(id)?;
    Ok((StoredMetadata::decode(&metadata)?, key))
}

/// A different secret must not be mistaken for a damaged index.
pub(crate) fn check_secret(files: &EncryptedFiles, found: &FoundFiles) -> Result<(), BoxError> {
    if (found.metadata.iter()).any(|id| read_metadata(files, *id).is_ok()) {
        return Ok(());
    }
    Err(
        "no local object can be decrypted, they are encrypted with a different secret, or \
         all metadata files are missing or damaged"
            .into(),
    )
}

/// Adds objects that are missing in the index, and deletes files that are not needed.
pub(crate) fn update_index(
    files: &EncryptedFiles,
    index: &ObjectIndex,
    mut entries: BTreeMap<String, IndexEntry>,
    found: &FoundFiles,
    progress: &Progress,
) -> Result<Changes, BoxError> {
    let mut changes = BTreeMap::new();
    for entry in entries.values() {
        // They stay in the index, so that a loss is noticed, and the files can still be restored.
        for (part, ids) in [
            (Part::Content, &found.content),
            (Part::Metadata, &found.metadata),
        ] {
            if !ids.contains(&entry.id) {
                let name = EncryptedFiles::file_name(entry.id, part);
                eprintln!("the file {name} of a local object is missing");
            }
        }
    }
    let known: HashSet<_> = entries.values().map(|entry| entry.id).collect();
    let mut last_version = entries.values().map(|entry| entry.version).max();
    let mut outdated = Vec::new();
    let unknown: Vec<_> = found.metadata.difference(&known).collect();
    for (done, id) in unknown.iter().copied().enumerate() {
        progress.report("reading metadata", done, unknown.len())?;
        let name = EncryptedFiles::file_name(*id, Part::Metadata);
        let metadata = match read_metadata(files, *id) {
            Ok((metadata, _)) => metadata,
            Err(error) => {
                eprintln!("ignoring the metadata file {name}: {error}");
                continue;
            }
        };
        last_version = last_version.max(Some(metadata.version));
        if !found.content.contains(id) {
            eprintln!("ignoring the metadata file {name}: its content is missing");
            continue;
        }

        let entry = IndexEntry::new(*id, &metadata);
        if let Some(other) = entries.get(&metadata.key) {
            // Files are only deleted if there is a complete object with a higher version. The
            // index alone is not enough to know that.
            let is_complete = found.content.contains(&other.id)
                && read_metadata(files, other.id).is_ok_and(|(other, _)| other.key == metadata.key);
            let is_newer = other.version > entry.version;
            if is_complete {
                let id = if is_newer { *id } else { other.id };
                outdated.push((metadata.key.clone(), id));
            }
            // Reading the object fails if its metadata is damaged, instead of returning an old
            // version. It can still be restored.
            if is_newer && found.content.contains(&other.id) {
                continue;
            }
        }
        changes.insert(metadata.key.clone(), entry.clone());
        entries.insert(metadata.key, entry);
    }
    if !changes.is_empty() {
        index.change(
            changes
                .iter()
                .map(|(key, e)| (key.as_str(), Some(e.clone()))),
        )?;
    }

    let unused = found.content.difference(&found.metadata);
    let unused: Vec<_> = unused.filter(|id| !known.contains(id)).collect();
    let total = outdated.len() + unused.len();
    let mut not_deleted = Vec::new();
    for (done, (key, id)) in outdated.into_iter().enumerate() {
        progress.report(DELETING, done, total)?;
        if let Err(error) = files.delete(id) {
            eprintln!("could not delete a replaced local object yet: {error}");
            not_deleted.push((key, id));
        }
    }
    for (done, id) in unused.iter().enumerate() {
        progress.report(DELETING, total - unused.len() + done, total)?;
        if let Err(error) = files.delete_part(**id, Part::Content) {
            let name = EncryptedFiles::file_name(**id, Part::Content);
            eprintln!("could not delete the unused file {name}: {error}");
        }
    }
    Ok(Changes {
        last_version: last_version.unwrap_or(0),
        not_deleted,
    })
}
