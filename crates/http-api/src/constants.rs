//! All constants of this crate (CODE-1).

use std::time::Duration;

use axum::http::{HeaderName, HeaderValue, header};

use crate::web_app::{AppsFiles, ConsoleFiles, WebApp};

// Codes for apps.

/// Short, because everybody who sees a code can use it.
pub(crate) const CODE_DURATION: Duration = Duration::from_secs(2 * 60);

/// The name of the list (DATA-5).
pub(crate) const APP_CODES: &str = "app-codes";

// Descriptions of the health.

pub(crate) const HEALTH_WORKS: &str = "Healthy or degraded.";
pub(crate) const HEALTH_UNAVAILABLE: &str =
    "Unavailable, or the token can not be checked right now.";

// Descriptions of the logins.

pub(crate) const LOGIN_UNAVAILABLE: &str = "This login is not available right now.";

// Paths.

/// The part of a path that only administrators can use.
pub(crate) const ADMIN: &str = "admin";

pub(crate) const SESSION_PATH: &str = "/session";

pub(crate) const APP_CODE_PATH: &str = "/session/app/code";

pub(crate) const CONFIGURATION_PATH: &str = "/configuration";

pub(crate) const SETTINGS_PATH: &str = "/settings";

// Descriptions of the settings.

/// Several people can have the credentials, and would change the settings of each other.
pub(crate) const NO_ACCOUNT: &str =
    "Several people can use this token, so it has no settings of its own.";

// Tokens and logins.

/// Everybody can send answers to a login, so they are smaller than what is usually allowed.
pub(crate) const MAX_LOGIN_SIZE: usize = 16 * 1024;

pub(crate) const TOKEN_SCHEME: &[u8] = b"Bearer ";

// Protective headers.

/// Everything comes from this node. Nothing in a page can be a script or a style itself, no other page
/// can contain this one, and forms are only sent by scripts. Images can be part of the styles.
macro_rules! policy {
    ($styles:literal) => {
        concat!(
            "default-src 'none'; script-src 'self'; style-src 'self'",
            $styles,
            "; font-src 'self'; img-src 'self' data:; connect-src 'self'; base-uri 'self'; ",
            "form-action 'none'; frame-ancestors 'none'"
        )
    };
}

pub(crate) use policy;

pub(crate) const HEADERS: [(HeaderName, &str); 6] = [
    (header::CONTENT_SECURITY_POLICY, policy!("")),
    // For browsers that do not know `frame-ancestors`.
    (header::X_FRAME_OPTIONS, "DENY"),
    // Otherwise a stored value could be used as a script or a page.
    (header::X_CONTENT_TYPE_OPTIONS, "nosniff"),
    (header::REFERRER_POLICY, "no-referrer"),
    (
        HeaderName::from_static("cross-origin-opener-policy"),
        "same-origin",
    ),
    (
        HeaderName::from_static("cross-origin-resource-policy"),
        "same-origin",
    ),
];

// The ports for everybody.

/// So that enough files are left for everything else.
pub(crate) const MAX_HTTPS: usize = 512;
/// Several users can be behind the same router, and each browser opens some connections.
pub(crate) const MAX_HTTPS_PER_CLIENT: usize = 64;
pub(crate) const MAX_HTTP: usize = 128;
pub(crate) const MAX_HTTP_PER_CLIENT: usize = 16;
pub(crate) const TLS_TIMEOUT: Duration = Duration::from_secs(10);
/// How long to wait before a port that is not free is tried again.
pub(crate) const RETRY: Duration = Duration::from_secs(if cfg!(test) { 1 } else { 10 });
/// Tells browsers to only use HTTPS for the next 180 days.
pub(crate) const ONLY_HTTPS: HeaderValue = HeaderValue::from_static("max-age=15552000");
pub(crate) const PROOFS: &str = "/.well-known/acme-challenge/";
pub(crate) const HTTPS_PORT: u16 = 443;

// Connections of clients.

/// For the headers of a request, also how long a connection can be open without one.
pub(crate) const HEADER_TIMEOUT: Duration = Duration::from_secs(if cfg!(test) { 1 } else { 30 });
/// How long nothing of the content of a request arrives, or nothing of an answer is taken.
pub(crate) const STALLED: Duration = Duration::from_secs(if cfg!(test) { 1 } else { 30 });

// The web apps.

pub(crate) const INDEX: &str = "index.html";
/// Angular adds the styles of its components to the page while it runs, with the nonce at this place.
pub(crate) const NONCE_PLACEHOLDER: &str = "CSP_NONCE";

/// For administrators.
pub(crate) const CONSOLE: WebApp = WebApp {
    path: "/console/",
    file: ConsoleFiles::get,
};
/// Where users connect their apps.
pub(crate) const APPS: WebApp = WebApp {
    path: "/apps/",
    file: AppsFiles::get,
};
