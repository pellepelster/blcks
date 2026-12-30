//! Headers that tell the browser what it must not do. They limit the damage of an error in the web app,
//! which knows the token of the user.

use axum::http::HeaderValue;
use axum::response::Response;

use crate::constants::{HEADERS, policy};

/// Also allows the styles with this nonce, which must be a different one for each response.
pub(crate) fn policy_with_style_nonce(nonce: &str) -> String {
    format!(policy!(" 'nonce-{}'"), nonce)
}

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
