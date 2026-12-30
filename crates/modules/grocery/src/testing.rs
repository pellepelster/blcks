//! For the tests of other crates, which only need that there is something.

use crate::GroceryModule;

/// Stores a photo of the user and a small copy of it.
pub async fn add_photo_with_copy(module: &GroceryModule, user: &str, photo: &[u8]) {
    let photo = module.add_photo(user, photo).await.unwrap();
    let copy = module.own_photo(user, photo.id, Some(128)).await;
    copy.unwrap();
}
