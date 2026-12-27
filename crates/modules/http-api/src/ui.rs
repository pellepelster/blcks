//! Serves the web app, which is built from the `ui` directory and included in the binary.

// Debug builds read the files of the web app from disk, which are no data of the node (DATA-3).
#![allow(clippy::disallowed_methods)]

use axum::http::{StatusCode, Uri, header};
use axum::response::{IntoResponse, Response};
use rust_embed::Embed;

const INDEX: &str = "index.html";

/// Release builds include the files, debug builds read them from disk.
#[derive(Embed)]
#[folder = "../../../ui/dist"]
// Allows to build and test everything else without Node.js.
#[allow_missing = true]
struct Files;

pub fn is_included() -> bool {
    Files::get(INDEX).is_some()
}

pub async fn serve(uri: Uri) -> Response {
    let path = uri.path().trim_start_matches('/');
    let is_file = path
        .rsplit('/')
        .next()
        .is_some_and(|name| name.contains('.'));
    let path = if is_file {
        path
    } else if path.starts_with("v1/") {
        return StatusCode::NOT_FOUND.into_response();
    } else {
        // The pages of the app only exist in the browser.
        INDEX
    };
    let Some(file) = Files::get(path) else {
        return StatusCode::NOT_FOUND.into_response();
    };

    // Names of scripts, styles and fonts contain a hash of their content.
    let cache = match path.rsplit('.').next() {
        Some("js" | "css" | "woff" | "woff2") => "public, max-age=31536000, immutable",
        _ => "no-cache",
    };
    let headers = [
        (header::CONTENT_TYPE, file.metadata.mimetype().to_string()),
        (header::CACHE_CONTROL, cache.to_string()),
    ];
    (headers, file.data).into_response()
}
