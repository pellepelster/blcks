//! Uses a server on this machine in place of OpenRouter, so nothing is sent to it.

use std::sync::Arc;

use blcks_settings::accept;
use serde_json::{Value, json};
use tokio::io::{AsyncBufReadExt, AsyncReadExt, AsyncWriteExt, BufReader};
use tokio::net::TcpListener;

use super::*;

const KEY: &str = "key-1";
const IMAGE: &[u8] = b"image";

/// The settings of the cluster, without a cluster.
#[derive(Clone)]
struct TestSettings(Arc<Mutex<Settings>>);

#[async_trait]
impl ConfigurationSource for TestSettings {
    async fn settings(&self) -> Result<Option<Settings>, BoxError> {
        let values = self.0.lock().unwrap().clone();
        Ok(ENABLED.is_on(&values).then_some(values))
    }
}

fn values(changes: Value) -> Settings {
    let settings = [ENABLED.setting(), &API_KEY, &VISION_MODEL, &SPEECH_MODEL];
    let changes = accept(&settings, changes.as_object().unwrap()).0;
    Settings::default().with(&changes)
}

type Answer = (u16, String);

/// Answers all requests in the same way, until the answer is changed.
struct Server {
    url: String,
    answer: Arc<Mutex<Answer>>,
    /// The first line, the authorization and the content of all requests.
    requests: Arc<Mutex<Vec<(String, String, Value)>>>,
}

impl Server {
    async fn start() -> Self {
        let listener = TcpListener::bind(("127.0.0.1", 0)).await.unwrap();
        let server = Self {
            url: format!("http://{}", listener.local_addr().unwrap()),
            answer: Arc::new(Mutex::new((200, "{}".to_string()))),
            requests: Arc::default(),
        };
        let (answer, requests) = (server.answer.clone(), server.requests.clone());
        tokio::spawn(async move {
            loop {
                let (mut stream, _) = listener.accept().await.unwrap();
                let mut reader = BufReader::new(&mut stream);
                let mut head = Vec::new();
                loop {
                    let mut line = String::new();
                    reader.read_line(&mut line).await.unwrap();
                    if line.trim().is_empty() {
                        break;
                    }
                    head.push(line.trim().to_string());
                }
                let header = |name: &str| {
                    let mut values = head.iter().filter_map(|line| line.split_once(": "));
                    let value = values.find(|(key, _)| key.eq_ignore_ascii_case(name));
                    value.map_or(String::new(), |(_, value)| value.to_string())
                };
                let mut content = vec![0; header("content-length").parse().unwrap_or(0)];
                reader.read_exact(&mut content).await.unwrap();
                let content = serde_json::from_slice(&content).unwrap_or(Value::Null);
                let request = (head[0].clone(), header("authorization"), content);
                requests.lock().unwrap().push(request);
                let (status, body) = answer.lock().unwrap().clone();
                let head = format!(
                    "HTTP/1.1 {status} Status\r\nLocation: /other\r\nConnection: close\r\n\
                     Content-Length: {}\r\n\r\n",
                    body.len()
                );
                // Fails if the client does not read all of it.
                let _ = stream.write_all((head + &body).as_bytes()).await;
            }
        });
        server
    }

    fn answers(&self, status: u16, content: impl ToString) {
        *self.answer.lock().unwrap() = (status, content.to_string());
    }

    fn says(&self, text: &str) {
        self.answers(
            200,
            json!({ "choices": [{ "message": { "content": text } }] }),
        );
    }

    fn module(&self, settings: Value) -> (OpenRouterModule, TestSettings) {
        let settings = TestSettings(Arc::new(Mutex::new(values(settings))));
        let client = Client::with_url(&self.url, false).unwrap();
        (
            OpenRouterModule::with_client(settings.clone(), client),
            settings,
        )
    }

    fn enabled(&self) -> OpenRouterModule {
        self.module(json!({ "enabled": true, "api-key": KEY })).0
    }

    fn take_requests(&self) -> Vec<(String, String, Value)> {
        std::mem::take(&mut self.requests.lock().unwrap())
    }
}

fn health(status: &str, error: Option<&str>) -> Value {
    json!({ "status": status, "details": { "error": error } })
}

async fn health_of(module: &OpenRouterModule) -> Value {
    serde_json::to_value(module.health().await).unwrap()
}

fn question(schema: Option<Value>) -> Question<'static> {
    Question {
        prompt: "Which color?",
        image: IMAGE,
        content_type: "image/png",
        schema,
        timeout: TEXT_TIMEOUT,
    }
}

#[tokio::test]
async fn reads_the_text_of_an_image() {
    let server = Server::start().await;
    let module = server.enabled();
    server.says(" two\nlines\n");
    assert_eq!(module.text(IMAGE, "image/png").await.unwrap(), "two\nlines");
    let requests = server.take_requests();
    let [(line, authorization, content)] = &requests[..] else {
        panic!("{requests:?}");
    };
    assert_eq!(line, "POST /chat/completions HTTP/1.1");
    assert_eq!(authorization, "Bearer key-1");
    let expected = json!({
        "model": "anthropic/claude-haiku-5.5",
        "temperature": 0,
        "max_tokens": 4096,
        "messages": [{ "role": "user", "content": [
            { "type": "text", "text": TEXT_PROMPT },
            { "type": "image_url", "image_url": { "url": "data:image/png;base64,aW1hZ2U=" } },
        ] }],
        "provider": { "data_collection": "deny" },
    });
    assert_eq!(*content, expected);

    for nothing in ["<no text>", " "] {
        server.says(nothing);
        assert_eq!(module.text(IMAGE, "image/png").await.unwrap(), "");
    }
    let error = module.text(IMAGE, "text/plain").await;
    assert_eq!(error, Err(OpenRouterError::UnsupportedType));
}

#[tokio::test]
async fn answers_a_question_about_an_image() {
    let server = Server::start().await;
    let settings = json!({ "enabled": true, "api-key": KEY, "vision-model": "a/b" });
    let (module, _) = server.module(settings);
    server.says(r#" {"color": "red"}"#);
    let schema = json!({ "name": "color", "schema": { "type": "object" } });
    let answer = module.ask(question(Some(schema.clone()))).await;
    // It is not changed.
    assert_eq!(answer.unwrap(), r#" {"color": "red"}"#);
    let (_, _, content) = server.take_requests().remove(0);
    assert_eq!(content["model"], "a/b");
    assert_eq!(content["messages"][0]["content"][0]["text"], "Which color?");
    let expected = json!({ "type": "json_schema", "json_schema": schema });
    assert_eq!(content["response_format"], expected);
    assert_eq!(content["provider"]["data_collection"], "deny");
}

#[tokio::test]
async fn writes_down_a_recording() {
    let server = Server::start().await;
    let module = server.enabled();
    server.answers(200, json!({ "text": " hello " }));
    assert_eq!(
        module.transcription(b"wave", "audio/wav").await.unwrap(),
        "hello"
    );
    let expected = json!({
        "model": "openai/whisper-large-v3-turbo",
        "input_audio": { "data": "d2F2ZQ==", "format": "wav" },
        "provider": { "data_collection": "deny" },
    });
    let (line, _, content) = server.take_requests().remove(0);
    assert_eq!(line, "POST /audio/transcriptions HTTP/1.1");
    assert_eq!(content, expected);
    let error = module.transcription(b"", "audio/mpeg").await;
    assert_eq!(error, Err(OpenRouterError::UnsupportedType));
}

#[tokio::test]
async fn sends_nothing_while_it_is_off() {
    let server = Server::start().await;
    let (module, settings) = server.module(json!({ "api-key": KEY }));
    assert_eq!(
        module.text(IMAGE, "image/png").await,
        Err(OpenRouterError::Off)
    );
    let error = module.ask(question(None)).await;
    assert_eq!(error, Err(OpenRouterError::Off));
    let error = module.transcription(b"", "audio/wav").await;
    assert_eq!(error, Err(OpenRouterError::Off));
    let (old, new) = (values(json!({})), values(json!({ "api-key": "new" })));
    assert!(module.check_configuration(&old, &new).await.is_empty());
    assert_eq!(health_of(&module).await, health("healthy", None));
    assert_eq!(server.take_requests(), []);

    // Without a restart.
    *settings.0.lock().unwrap() = values(json!({ "enabled": true, "api-key": KEY }));
    server.says("text");
    assert_eq!(module.text(IMAGE, "image/png").await.unwrap(), "text");
}

#[tokio::test]
async fn checks_a_new_key() {
    let server = Server::start().await;
    let (module, _) = server.module(json!({}));
    let off = values(json!({ "api-key": KEY }));
    let on = values(json!({ "enabled": true, "api-key": KEY }));
    let other = values(json!({ "enabled": true, "api-key": "key-2" }));
    let without = values(json!({ "enabled": true }));
    let model = values(json!({ "enabled": true, "api-key": KEY, "vision-model": "a/b" }));

    let problems = module.check_configuration(&off, &without).await;
    assert_eq!(problems, [Problem::from(&texts::NO_KEY)]);
    assert!(module.check_configuration(&on, &model).await.is_empty());
    assert_eq!(server.take_requests(), []);

    for (old, new, key) in [(&off, &on, "key-1"), (&on, &other, "key-2")] {
        for (status, expected) in [
            (200, None),
            (401, Some(Problem::from(&texts::KEY_REFUSED))),
            (
                500,
                Some(Problem::from(&texts::KEY_NOT_CHECKED).of_kind(Kind::External)),
            ),
        ] {
            server.answers(status, "{}");
            let problems = module.check_configuration(old, new).await;
            assert_eq!(problems, Vec::from_iter(expected));
            let request = "GET /key HTTP/1.1".to_string();
            let expected = (request, format!("Bearer {key}"), Value::Null);
            assert_eq!(server.take_requests(), [expected]);
        }
    }
}

#[tokio::test]
async fn module_4_health_tells_if_openrouter_can_not_be_used() {
    let server = Server::start().await;
    let (module, settings) = server.module(json!({ "enabled": true, "api-key": KEY }));
    assert_eq!(health_of(&module).await, health("healthy", None));
    server.answers(401, "{}");
    let error = module.text(IMAGE, "image/png").await;
    assert_eq!(error, Err(OpenRouterError::KeyRefused));
    let refused = health("degraded", Some("OpenRouter refused the API key"));
    assert_eq!(health_of(&module).await, refused);
    // Could be because of the file.
    server.answers(400, "{}");
    let error = module.text(IMAGE, "image/png").await;
    assert_eq!(error, Err(OpenRouterError::Status(400)));
    assert_eq!(health_of(&module).await, refused);

    // Another node could have saved the new key.
    let first = settings.0.lock().unwrap().clone();
    *settings.0.lock().unwrap() = values(json!({ "enabled": true, "api-key": "key-2" }));
    assert_eq!(health_of(&module).await, health("healthy", None));
    *settings.0.lock().unwrap() = first;
    server.says("");
    module.text(IMAGE, "image/png").await.unwrap();
    assert_eq!(health_of(&module).await, health("healthy", None));

    let settings = TestSettings(Arc::new(Mutex::new(values(
        json!({ "enabled": true, "api-key": KEY }),
    ))));
    let unused = TcpListener::bind(("127.0.0.1", 0)).await.unwrap();
    let url = format!("http://{}", unused.local_addr().unwrap());
    drop(unused);
    let client = Client::with_url(&url, false).unwrap();
    let module = OpenRouterModule::with_client(settings, client);
    let error = module.text(IMAGE, "image/png").await;
    assert_eq!(error, Err(OpenRouterError::NotReachable));
    let expected = health("degraded", Some("OpenRouter can not be reached"));
    assert_eq!(health_of(&module).await, expected);
}

#[tokio::test]
async fn an_answer_that_was_cut_off_is_an_error() {
    let server = Server::start().await;
    let module = server.enabled();
    for (reason, expected) in [("stop", true), ("length", false)] {
        let choice = json!({ "finish_reason": reason, "message": { "content": "two" } });
        server.answers(200, json!({ "choices": [choice] }));
        assert_eq!(
            module.text(IMAGE, "image/png").await.is_ok(),
            expected,
            "{reason}"
        );
    }
}

#[tokio::test]
async fn module_6_errors_contain_no_answers_and_no_key() {
    let server = Server::start().await;
    let module = server.enabled();
    let error = json!({ "error": { "message": "private" } });
    let large = "a".repeat(1024 * 1024);
    let large = json!({ "choices": [{ "message": { "content": large } }] });
    for (status, content) in [
        (200, "private".to_string()),
        (200, "[]".to_string()),
        (200, "{}".to_string()),
        (200, error.to_string()),
        (200, large.to_string()),
        (402, error.to_string()),
        // The key is not sent to another server.
        (307, error.to_string()),
    ] {
        server.answers(status, content);
        let error = module.text(IMAGE, "image/png").await.unwrap_err();
        let expected = match status {
            200 => OpenRouterError::UnexpectedAnswer,
            _ => OpenRouterError::Status(status),
        };
        assert_eq!(error, expected);
        let text = format!("{error} {error:?}");
        assert!(!text.contains("private") && !text.contains(KEY), "{text}");
        assert_eq!(server.take_requests().len(), 1);
    }
}

#[tokio::test]
async fn only_uses_encrypted_connections() {
    let server = Server::start().await;
    let client = Client::with_url(&server.url, true).unwrap();
    assert_eq!(
        client.check_key(KEY).await,
        Err(OpenRouterError::NotReachable)
    );
    assert_eq!(server.take_requests(), []);
    assert!(CONFIGURATION.check().is_ok());
    assert!(client::Client::new(None).is_ok());
    // Only a test server on the same machine can do without.
    for url in [
        "http://127.0.0.1:1",
        "http://localhost:1/",
        "http://[::1]:1",
        "https://example.org",
    ] {
        assert!(client::Client::new(Some(url)).is_ok(), "{url}");
    }
    for url in [
        "http://example.org",
        "http://127.0.0.1.example.org",
        "http://10.0.0.1",
        "ftp://localhost",
        "x",
    ] {
        assert!(client::Client::new(Some(url)).is_err(), "{url}");
    }
}

/// Possible if one administrator removes the key while another one turns on the module.
#[tokio::test]
async fn module_4_is_degraded_without_a_key() {
    let settings = TestSettings(Arc::new(Mutex::new(values(json!({ "enabled": true })))));
    let module = OpenRouterModule::new(settings, &OpenRouterParameters::default()).unwrap();
    let expected = health("degraded", Some("there is no API key"));
    assert_eq!(health_of(&module).await, expected);
    // Nothing is sent.
    let no_key = Err(OpenRouterError::NoKey);
    assert_eq!(module.check_ready().await, no_key);
    assert_eq!(
        module.text(IMAGE, "image/png").await,
        Err(OpenRouterError::NoKey)
    );
}
