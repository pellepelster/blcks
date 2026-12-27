//! Headers that tell the browser what it must not do. They limit the damage of an error in the web app,
//! which knows the token of the user.

use axum::http::{HeaderName, HeaderValue, header};
use axum::response::Response;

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

/// Also allows the styles with this nonce, which must be a different one for each response.
pub(crate) fn policy_with_style_nonce(nonce: &str) -> String {
    format!(policy!(" 'nonce-{}'"), nonce)
}

const HEADERS: [(HeaderName, &str); 6] = [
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

/// Applies to all responses, also to those of the API and to errors. Keeps headers that are already set.
pub(crate) async fn protect(mut response: Response) -> Response {
    for (name, value) in HEADERS {
        let headers = response.headers_mut();
        headers
            .entry(name)
            .or_insert(HeaderValue::from_static(value));
    }
    response
}
