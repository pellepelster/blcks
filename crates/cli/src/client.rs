//! Sends requests to the API of a node.

use std::error::Error as _;
use std::io::{self, Write};

use reqwest::header::{AUTHORIZATION, CONTENT_TYPE, HeaderMap, HeaderValue};
use reqwest::redirect::Policy;
use reqwest::{Method, RequestBuilder, Response, StatusCode, Url};
use serde::Serialize;
use serde_json::Value;

use crate::constants::{CONNECT_TIMEOUT, NOT_LOGGED_IN, READ_TIMEOUT, TOKEN_VARIABLE};
use crate::error::Error;
use crate::model::{ApiError, ApiErrors};

pub(crate) struct Client {
    /// Without a slash at the end.
    url: String,
    http: reqwest::Client,
}

impl Client {
    pub(crate) fn new(url: &str, token: &str) -> Result<Self, Error> {
        let (url, is_local) = check_url(url)?;
        let mut authorization = HeaderValue::from_str(&format!("Bearer {token}"))
            .map_err(|_| Error::input(format!("{TOKEN_VARIABLE} is not a valid token")))?;
        authorization.set_sensitive(true);
        let unexpected = |error: &dyn std::fmt::Display| Error::Unexpected(error.to_string());
        let tls = blcks_tls::client_config(blcks_tls::web_roots());
        let http = reqwest::Client::builder()
            .tls_backend_preconfigured(tls.map_err(|error| unexpected(&error))?)
            .https_only(!is_local)
            // The token is only for this node.
            .redirect(Policy::none())
            .no_proxy()
            .connect_timeout(CONNECT_TIMEOUT)
            .read_timeout(READ_TIMEOUT)
            .default_headers(HeaderMap::from_iter([(AUTHORIZATION, authorization)]))
            .build()
            .map_err(|error| unexpected(&error))?;
        Ok(Self { url, http })
    }

    pub(crate) async fn get(&self, path: &str) -> Result<Value, Error> {
        json_of(self.send(self.request(Method::GET, path)).await?).await
    }

    /// Without a body if there is no content.
    pub(crate) async fn send_json(
        &self,
        method: Method,
        path: &str,
        content: Option<&impl Serialize>,
    ) -> Result<Value, Error> {
        let mut request = self.request(method, path);
        if let Some(content) = content {
            request = request.json(content);
        }
        json_of(self.send(request).await?).await
    }

    pub(crate) async fn get_text(&self, path: &str) -> Result<String, Error> {
        let response = self.send(self.request(Method::GET, path)).await?;
        response.text().await.map_err(|error| self.no_answer(error))
    }

    pub(crate) async fn put_text(&self, path: &str, text: String) -> Result<(), Error> {
        let request = self.request(Method::PUT, path);
        let request = request.header(CONTENT_TYPE, "text/plain; charset=utf-8");
        self.send(request.body(text)).await.map(drop)
    }

    /// Any request. JSON is returned, and everything else is written as it arrives, e.g. a photo or changes.
    pub(crate) async fn call(
        &self,
        method: Method,
        path: &str,
        content: Option<&Value>,
    ) -> Result<Value, Error> {
        let mut request = self.request(method, path);
        if let Some(content) = content {
            request = request.json(content);
        }
        let mut response = self.send(request).await?;
        if is_json(&response) {
            return json_of(response).await;
        }
        let mut output = io::stdout().lock();
        while let Some(part) = (response.chunk().await).map_err(|error| self.no_answer(error))? {
            output.write_all(&part)?;
            output.flush()?;
        }
        Ok(Value::Null)
    }

    /// The path starts with a slash, so it never changes the host.
    fn request(&self, method: Method, path: &str) -> RequestBuilder {
        self.http.request(method, format!("{}{path}", self.url))
    }

    async fn send(&self, request: RequestBuilder) -> Result<Response, Error> {
        let response = request.send().await;
        let response = response.map_err(|error| self.no_answer(error))?;
        let status = response.status();
        // The health is the usual content, also if the node is unavailable (API-1).
        if status.is_success() || status == StatusCode::SERVICE_UNAVAILABLE && is_json(&response) {
            return Ok(response);
        }
        let content = response.text().await.unwrap_or_default();
        Err(rejected(status, &content))
    }

    fn no_answer(&self, error: reqwest::Error) -> Error {
        // Only the first cause tells what happened.
        let mut reason = error.to_string();
        let mut source = error.source();
        while let Some(cause) = source {
            reason = cause.to_string();
            source = cause.source();
        }
        let url = self.url.clone();
        Error::NoAnswer { url, reason }
    }
}

fn is_json(response: &Response) -> bool {
    let content_type = response.headers().get(CONTENT_TYPE);
    let content_type = content_type.and_then(|value| value.to_str().ok());
    content_type.is_some_and(|value| value.starts_with("application/json"))
}

/// Null if there is no content.
async fn json_of(response: Response) -> Result<Value, Error> {
    let status = response.status();
    let content = response.text().await;
    let content = content.map_err(|error| Error::Unexpected(error.to_string()))?;
    if content.is_empty() {
        return Ok(Value::Null);
    }
    let value: Value =
        serde_json::from_str(&content).map_err(|error| Error::Unexpected(error.to_string()))?;
    if !status.is_success() && value.get("errors").is_some() {
        return Err(rejected(status, &content));
    }
    Ok(value)
}

fn rejected(status: StatusCode, content: &str) -> Error {
    let Ok(ApiErrors { errors }) = serde_json::from_str(content) else {
        return Error::Unexpected(format!("{status}, is this the address of a node?"));
    };
    let mut messages: Vec<_> = errors.iter().map(message_of).collect();
    if errors.iter().any(|error| error.code == NOT_LOGGED_IN) {
        messages.push(format!(
            "The node does not accept the token in {TOKEN_VARIABLE}."
        ));
    }
    Error::Rejected(messages.join("\n"))
}

pub(crate) fn message_of(error: &ApiError) -> String {
    match &error.field {
        Some(field) => format!("{field}: {}", error.message),
        None => error.message.clone(),
    }
}

/// The URL, and whether it stays on this computer. Only then the token can be sent without encryption.
fn check_url(url: &str) -> Result<(String, bool), Error> {
    let invalid =
        |problem| Error::input(format!("the URL {problem}, e.g. https://blcks.example.org"));
    let parsed = Url::parse(url).map_err(|_| invalid("is not valid"))?;
    let is_local = matches!(parsed.host_str(), Some("127.0.0.1" | "[::1]" | "localhost"));
    match parsed.scheme() {
        "https" => {}
        "http" if is_local => {}
        "http" => return Err(invalid("has to start with https://")),
        _ => return Err(invalid("is not valid")),
    }
    let has_more = parsed.path() != "/" || parsed.query().is_some() || parsed.fragment().is_some();
    if has_more || !parsed.username().is_empty() || parsed.password().is_some() {
        return Err(invalid("can only have a host and a port"));
    }
    Ok((parsed.as_str().trim_end_matches('/').to_string(), is_local))
}

/// One part of a path, e.g. `a%2Fb` for `a/b`.
pub(crate) fn encode(part: &str) -> Result<String, Error> {
    if matches!(part, "" | "." | "..") {
        return Err(Error::input(format!("`{part}` can not be used in a path")));
    }
    let mut encoded = String::with_capacity(part.len());
    for byte in part.bytes() {
        if byte.is_ascii_alphanumeric() || b"-._~".contains(&byte) {
            encoded.push(byte.into());
        } else {
            encoded.push_str(&format!("%{byte:02X}"));
        }
    }
    Ok(encoded)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_token_is_never_sent_unencrypted_to_others() {
        for (url, expected) in [
            (
                "https://blcks.example.org/",
                ("https://blcks.example.org", false),
            ),
            (
                "https://blcks.example.org:8443",
                ("https://blcks.example.org:8443", false),
            ),
            ("http://127.0.0.1:9090", ("http://127.0.0.1:9090", true)),
            ("http://localhost:9090/", ("http://localhost:9090", true)),
            ("http://[::1]:9090", ("http://[::1]:9090", true)),
        ] {
            let (checked, is_local) = check_url(url).unwrap();
            assert_eq!((checked.as_str(), is_local), expected);
        }
        for wrong in [
            "",
            "blcks.example.org",
            "ftp://localhost",
            "http://blcks.example.org",
            "http://127.0.0.1.example.org",
            "http://localhost@example.org",
            "https://a:b@example.org",
            "https://example.org/v1",
            "https://example.org?a",
        ] {
            assert!(check_url(wrong).is_err(), "{wrong}");
        }
    }

    #[test]
    fn encodes_parts_of_a_path() {
        assert_eq!(encode("a/b c?%é-._~").unwrap(), "a%2Fb%20c%3F%25%C3%A9-._~");
        for wrong in ["", ".", ".."] {
            assert!(encode(wrong).is_err());
        }
    }

    #[test]
    fn api_1_shows_all_messages_of_the_node() {
        let content = r#"{"errors": [
            {"code": "a", "severity": "error", "message": "Wrong.", "field": "port"},
            {"code": "b", "severity": "error", "message": "Also wrong."}
        ]}"#;
        let error = rejected(StatusCode::BAD_REQUEST, content);
        assert_eq!(error.to_string(), "port: Wrong.\nAlso wrong.");
        let content = content.replace(r#""a""#, r#""api.unauthorized""#);
        let error = rejected(StatusCode::UNAUTHORIZED, &content).to_string();
        assert!(error.ends_with("the token in BLCKS_ADMIN_TOKEN."));
        let error = rejected(StatusCode::NOT_FOUND, "<html>").to_string();
        assert!(error.contains("404"), "{error}");
    }
}
