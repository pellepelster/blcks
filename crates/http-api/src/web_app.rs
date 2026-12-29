//! Serves the web apps, which are built from the directories `web/console` and
//! `web/apps` and included in the binary.

// Debug builds read the files of the web app from disk, which are no data of the node (DATA-3).
#![allow(clippy::disallowed_methods)]

use axum::http::{StatusCode, Uri, header};
use axum::response::{IntoResponse, Redirect, Response};
use rust_embed::{Embed, EmbeddedFile};
use uuid::Uuid;

use crate::headers::policy_with_style_nonce;

const INDEX: &str = "index.html";
/// Angular adds the styles of its components to the page while it runs, with the nonce at this place.
const NONCE_PLACEHOLDER: &str = "CSP_NONCE";

/// Release builds include the files, debug builds read them from disk.
#[derive(Embed)]
#[folder = "../../web/console/dist"]
// Allows to build and test everything else without Node.js.
#[allow_missing = true]
struct ConsoleFiles;

#[derive(Embed)]
#[folder = "../../web/apps/dist"]
#[allow_missing = true]
struct AppsFiles;

struct WebApp {
    /// Where it is. The same as the base in its `index.html`.
    path: &'static str,
    file: fn(&str) -> Option<EmbeddedFile>,
}

/// For administrators.
const CONSOLE: WebApp = WebApp {
    path: "/console/",
    file: ConsoleFiles::get,
};
/// Where users connect their apps.
const APPS: WebApp = WebApp {
    path: "/apps/",
    file: AppsFiles::get,
};

/// Whether the binary contains all of them.
pub(crate) fn are_included() -> bool {
    [CONSOLE, APPS]
        .iter()
        .all(|app| (app.file)(INDEX).is_some())
}

pub(crate) async fn serve(uri: Uri) -> Response {
    let path = uri.path();
    if path == "/" {
        // Not permanent, because browsers would never ask again.
        return Redirect::temporary(CONSOLE.path).into_response();
    }
    let in_app = |app: &WebApp| {
        // Also without the slash at the end.
        let is_root = app.path.strip_suffix('/') == Some(path);
        path.strip_prefix(app.path).or(is_root.then_some(INDEX))
    };
    let mut apps = [CONSOLE, APPS].into_iter();
    let Some((app, path)) = apps.find_map(|app| in_app(&app).map(|path| (app, path))) else {
        return StatusCode::NOT_FOUND.into_response();
    };
    let is_file = path
        .rsplit('/')
        .next()
        .is_some_and(|name| name.contains('.'));
    let path = if is_file {
        path
    } else {
        // The pages of the app only exist in the browser.
        INDEX
    };
    let Some(file) = (app.file)(path) else {
        return StatusCode::NOT_FOUND.into_response();
    };
    if path == INDEX {
        return page(&String::from_utf8_lossy(&file.data));
    }

    let cache = if has_hash(path) {
        "public, max-age=31536000, immutable"
    } else {
        "no-cache"
    };
    let headers = [
        (header::CONTENT_TYPE, file.metadata.mimetype().to_string()),
        (header::CACHE_CONTROL, cache.to_string()),
    ];
    (headers, file.data).into_response()
}

/// Whether the name contains a hash of the content, e.g. `main-1A2B3C4D.js`. Such a file never changes.
fn has_hash(path: &str) -> bool {
    let name = path.rsplit_once('.').map_or(path, |(name, _)| name);
    let hash = name.rsplit_once('-').map_or("", |(_, hash)| hash);
    let is_part = |byte: u8| byte.is_ascii_uppercase() || byte.is_ascii_digit();
    hash.len() == 8 && hash.bytes().all(is_part)
}

fn page(content: &str) -> Response {
    let nonce = Uuid::new_v4().simple().to_string();
    let headers = [
        (header::CONTENT_TYPE, "text/html; charset=utf-8".to_string()),
        (header::CACHE_CONTROL, "no-cache".to_string()),
        (
            header::CONTENT_SECURITY_POLICY,
            policy_with_style_nonce(&nonce),
        ),
    ];
    (headers, content.replace(NONCE_PLACEHOLDER, &nonce)).into_response()
}

#[cfg(test)]
mod tests {
    use axum::body::to_bytes;

    use super::*;

    #[test]
    fn only_files_with_a_hash_never_change() {
        for path in [
            "main-1A2B3C4D.js",
            "media/ibm-plex-sans-latin-400-normal-ABCDEFGH.woff2",
        ] {
            assert!(has_hash(path), "{path}");
        }
        for path in [
            "swagger/swagger-ui-bundle.js",
            "swagger/swagger-ui.css",
            "swagger/fonts/ibm-plex-sans-latin-400-normal.woff2",
            "favicon.ico",
        ] {
            assert!(!has_hash(path), "{path}");
        }
    }

    #[tokio::test]
    async fn is_only_below_its_own_path() {
        let sources = [
            (CONSOLE, include_str!("../../../web/console/src/index.html")),
            (APPS, include_str!("../../../web/apps/src/index.html")),
        ];
        for (app, source) in sources {
            assert!(source.contains(&format!("<base href=\"{}\" />", app.path)));
        }
        let response = serve(Uri::from_static("/")).await;
        assert_eq!(response.status(), StatusCode::TEMPORARY_REDIRECT);
        assert_eq!(response.headers()[header::LOCATION], CONSOLE.path);
        for path in [
            "/status",
            "/index.html",
            "/consoles",
            "/app",
            "/appstore",
            "/swagger/index.html",
            "/v1/",
        ] {
            let status = serve(Uri::from_static(path)).await.status();
            assert_eq!(status, StatusCode::NOT_FOUND, "{path}");
        }
    }

    #[tokio::test]
    async fn each_page_has_its_own_nonce() {
        let source = include_str!("../../../web/console/src/index.html");
        let mut nonces = Vec::new();
        for _ in 0..2 {
            let response = page(source);
            let policy = &response.headers()[header::CONTENT_SECURITY_POLICY];
            let policy = policy.to_str().unwrap().to_string();
            let content = to_bytes(response.into_body(), usize::MAX).await.unwrap();
            let content = String::from_utf8(content.to_vec()).unwrap();
            let (_, rest) = content.split_once("ngCspNonce=\"").unwrap();
            let nonce = rest.split_once('"').unwrap().0.to_string();
            assert_eq!(nonce.len(), 32);
            assert!(policy.contains(&format!("style-src 'self' 'nonce-{nonce}';")));
            assert!(policy.contains("script-src 'self';"), "{policy}");
            nonces.push(nonce);
        }
        assert_ne!(nonces[0], nonces[1]);
    }
}
