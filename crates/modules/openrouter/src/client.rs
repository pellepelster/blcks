//! Sends requests to OpenRouter. Errors never contain the key, what was sent or what was answered.

use std::sync::Arc;
use std::time::Duration;

use base64::Engine;
use base64::engine::general_purpose::STANDARD;
use blcks_module::BoxError;
use reqwest::redirect::Policy;
use reqwest::{Client as HttpClient, RequestBuilder, Response, StatusCode, Url};
use rustls::crypto::ring;
use rustls::{ClientConfig, RootCertStore};
use serde_json::{Value, json};

const URL: &str = "https://openrouter.ai/api/v1";

/// About 16,000 characters, more than the text of a page. Limits what a request can cost.
const MAX_COMPLETION_TOKENS: u32 = 4096;

/// Far more than an answer of this many tokens needs.
const MAX_ANSWER_SIZE: usize = 1024 * 1024;

const CONNECT_TIMEOUT: Duration = Duration::from_secs(10);
const KEY_TIMEOUT: Duration = Duration::from_secs(10);

#[derive(Clone, Debug, PartialEq, Eq, thiserror::Error)]
pub enum OpenRouterError {
    #[error("OpenRouter is turned off")]
    Off,
    #[error("there is no API key")]
    NoKey,
    #[error("OpenRouter refused the API key")]
    KeyRefused,
    #[error("OpenRouter can not be reached")]
    NotReachable,
    #[error("OpenRouter answered with the status {0}")]
    Status(u16),
    #[error("the answer of OpenRouter could not be used")]
    UnexpectedAnswer,
    #[error("this type of file is not supported")]
    UnsupportedType,
    #[error("the settings can not be read")]
    NoSettings,
}

pub(crate) struct Client {
    url: String,
    http: HttpClient,
}

impl Client {
    /// A different URL is only needed for tests. The connection must be encrypted, unless it stays on this
    /// machine.
    pub(crate) fn new(url: Option<&str>) -> Result<Self, BoxError> {
        let url = url.unwrap_or(URL).trim_end_matches('/');
        let host = Url::parse(url)?.host_str().map(str::to_string);
        let is_local = matches!(host.as_deref(), Some("127.0.0.1" | "[::1]" | "localhost"));
        let schemes: &[&str] = if is_local {
            &["http://", "https://"]
        } else {
            &["https://"]
        };
        if !schemes.iter().any(|scheme| url.starts_with(scheme)) {
            return Err("the connection to OpenRouter has to be encrypted".into());
        }
        Self::with_url(url, !is_local)
    }

    pub(crate) fn with_url(url: &str, https_only: bool) -> Result<Self, BoxError> {
        // Included in the program, because the system does not always have certificates.
        let roots = RootCertStore::from_iter(webpki_roots::TLS_SERVER_ROOTS.iter().cloned());
        // The same as for emails, so that the program contains only one.
        #[allow(deprecated)]
        let provider = Arc::new(ring::default_provider());
        let tls = ClientConfig::builder_with_provider(provider)
            .with_safe_default_protocol_versions()?
            .with_root_certificates(roots)
            .with_no_client_auth();
        let http = HttpClient::builder()
            .tls_backend_preconfigured(tls)
            .https_only(https_only)
            // The key and the files are only for OpenRouter.
            .redirect(Policy::none())
            .connect_timeout(CONNECT_TIMEOUT)
            .build()?;
        Ok(Self {
            url: url.to_string(),
            http,
        })
    }

    /// Sends nothing but the key. Tells whether it is accepted.
    pub(crate) async fn check_key(&self, key: &str) -> Result<(), OpenRouterError> {
        let request = self.http.get(format!("{}/key", self.url));
        send(request.timeout(KEY_TIMEOUT), key).await.map(drop)
    }

    /// Asks a model about an image, and returns the text of its answer.
    pub(crate) async fn ask(
        &self,
        key: &str,
        model: &str,
        question: Question<'_>,
    ) -> Result<String, OpenRouterError> {
        let Question {
            prompt,
            image,
            content_type,
            schema,
            timeout,
        } = question;
        if !content_type.starts_with("image/") {
            return Err(OpenRouterError::UnsupportedType);
        }
        let image = format!("data:{content_type};base64,{}", STANDARD.encode(image));
        let mut body = json!({
            "model": model,
            "temperature": 0,
            "max_tokens": MAX_COMPLETION_TOKENS,
            "messages": [{
                "role": "user",
                // The prompt first, as OpenRouter recommends.
                "content": [
                    { "type": "text", "text": prompt },
                    { "type": "image_url", "image_url": { "url": image } },
                ],
            }],
        });
        if let Some(schema) = schema {
            body["response_format"] = json!({ "type": "json_schema", "json_schema": schema });
        }
        let answer = self.post(key, "chat/completions", body, timeout).await?;
        let choice = (answer["choices"].get(0)).ok_or(OpenRouterError::UnexpectedAnswer)?;
        if choice["finish_reason"] == "length" {
            // The rest is missing.
            return Err(OpenRouterError::UnexpectedAnswer);
        }
        // A model can answer without a text, e.g. if there is nothing to say.
        Ok(choice["message"]["content"]
            .as_str()
            .unwrap_or("")
            .to_string())
    }

    pub(crate) async fn transcribe(
        &self,
        key: &str,
        model: &str,
        recording: &[u8],
        format: &str,
        timeout: Duration,
    ) -> Result<String, OpenRouterError> {
        let body = json!({
            "model": model,
            "input_audio": { "data": STANDARD.encode(recording), "format": format },
        });
        let answer = self
            .post(key, "audio/transcriptions", body, timeout)
            .await?;
        let text = answer["text"].as_str();
        Ok(text.ok_or(OpenRouterError::UnexpectedAnswer)?.to_string())
    }

    async fn post(
        &self,
        key: &str,
        path: &str,
        mut body: Value,
        timeout: Duration,
    ) -> Result<Value, OpenRouterError> {
        // Only providers that do not keep what they get.
        body["provider"] = json!({ "data_collection": "deny" });
        let request = self.http.post(format!("{}/{path}", self.url));
        let mut response = send(request.timeout(timeout).json(&body), key).await?;
        let mut content = Vec::new();
        while let Some(part) = response.chunk().await.map_err(not_reachable)? {
            content.extend_from_slice(&part);
            if content.len() > MAX_ANSWER_SIZE {
                return Err(OpenRouterError::UnexpectedAnswer);
            }
        }
        let answer: Value =
            serde_json::from_slice(&content).map_err(|_| OpenRouterError::UnexpectedAnswer)?;
        // Can also be a part of an answer with the status 200.
        if !answer.is_object() || !answer["error"].is_null() {
            return Err(OpenRouterError::UnexpectedAnswer);
        }
        Ok(answer)
    }
}

/// What a model is asked about an image.
pub struct Question<'a> {
    pub prompt: &'a str,
    pub image: &'a [u8],
    pub content_type: &'a str,
    /// The JSON schema of the answer with its name, as OpenRouter expects it. `None` for a text. Some
    /// providers ignore it, so the prompt also has to describe the answer.
    pub schema: Option<Value>,
    pub timeout: Duration,
}

async fn send(request: RequestBuilder, key: &str) -> Result<Response, OpenRouterError> {
    let response = request.bearer_auth(key).send().await;
    let response = response.map_err(not_reachable)?;
    match response.status() {
        StatusCode::OK => Ok(response),
        StatusCode::UNAUTHORIZED | StatusCode::FORBIDDEN => Err(OpenRouterError::KeyRefused),
        status => Err(OpenRouterError::Status(status.as_u16())),
    }
}

fn not_reachable(_: reqwest::Error) -> OpenRouterError {
    OpenRouterError::NotReachable
}
