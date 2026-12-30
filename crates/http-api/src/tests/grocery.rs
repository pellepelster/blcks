//! Checks the endpoints of the grocery lists. The tests of the module check its rules.

use std::sync::Mutex;
use std::sync::atomic::{AtomicBool, Ordering};

use axum::body::{Body, BodyDataStream};
use blcks_module::UserSettingsSource;
use blcks_module_grocery::{GroceryModule, GroceryStorage, Recognizer};
use blcks_module_openrouter::{OpenRouterError, Question};
use blcks_settings::accept;
use futures_util::StreamExt;
use tokio::time::timeout;

use super::*;

const ANNA: &str = "user-anna";
const BEN: &str = "user-ben";

struct Switch(Arc<AtomicBool>);

#[async_trait]
impl SettingsSource for Switch {
    async fn settings(&self) -> Result<Option<Settings>, BoxError> {
        let is_on = self.0.load(Ordering::SeqCst);
        Ok(is_on.then(Settings::default))
    }
}

/// Fails with the error, if there is one.
struct TestAi(Mutex<Option<OpenRouterError>>);

#[async_trait]
impl Recognizer for TestAi {
    async fn check(&self) -> Result<(), OpenRouterError> {
        match &*self.0.lock().unwrap() {
            Some(error @ (OpenRouterError::Off | OpenRouterError::NoKey)) => Err(error.clone()),
            _ => Ok(()),
        }
    }

    async fn ask(&self, _: Question<'_>) -> Result<String, OpenRouterError> {
        if let Some(error) = &*self.0.lock().unwrap() {
            return Err(error.clone());
        }
        let flour = json!({ "name": "Mehl", "quantity": 250.5, "unit": "g" });
        Ok(json!({ "ingredients": [flour, { "name": "Salz" }] }).to_string())
    }
}

/// Ben has not turned on the AI.
struct WithAi;

#[async_trait]
impl UserSettingsSource for WithAi {
    async fn user_settings(&self, account: &str) -> Result<Settings, BoxError> {
        let on = json!({ "ai": !account.starts_with("ben") });
        Ok(Settings::default().with(&accept(&[&AI], on.as_object().unwrap()).0))
    }
}

struct Test {
    router: Router,
    endpoints: Vec<(Method, String)>,
    openapi: Value,
    is_on: Arc<AtomicBool>,
    ai: Arc<TestAi>,
    _registry: Registry,
    _directory: TempDir,
}

impl Test {
    async fn new() -> Self {
        let directory = TempDir::new().unwrap();
        let Started {
            cluster,
            settings,
            mut registry,
            logins,
        } = start(&directory, &[TEST]).await;
        let is_on = Arc::new(AtomicBool::new(true));
        let ai = Arc::new(TestAi(Mutex::new(Some(OpenRouterError::Off))));
        let key = StorageKey::derive(&Secret::new("fedcba9876543210".repeat(2)).unwrap());
        let data = ControllerDataDirectory::new(directory.path());
        let storage = GroceryStorage::open(&data, &[key]).unwrap();
        let users = users_of(&cluster);
        let module = GroceryModule::new(
            storage,
            Switch(is_on.clone()),
            ai.clone(),
            users.clone(),
            WithAi,
        );
        let module = registry.start(module, pending()).await.unwrap();
        let api = Api::new(
            &cluster,
            &users,
            Some(&module),
            &settings,
            &registry,
            logins,
            false,
        );
        let api = api.unwrap();
        let endpoints = api.endpoints.protected.iter();
        Self {
            endpoints: endpoints
                .map(|endpoint| (endpoint.method.clone(), format!("/v1{}", endpoint.path)))
                .collect(),
            openapi: serde_json::from_str(&api.openapi()).unwrap(),
            router: router(api),
            is_on,
            ai,
            _registry: registry,
            _directory: directory,
        }
    }

    fn grocery_endpoints(&self) -> Vec<(Method, String)> {
        let own = self.endpoints.iter().filter(|(_, path)| {
            path.starts_with("/v1/grocery/") && !path.starts_with("/v1/grocery/admin/")
        });
        own.cloned().collect()
    }

    async fn send(
        &self,
        token: &str,
        method: Method,
        path: &str,
        body: impl Into<Body>,
    ) -> Response {
        self.send_in(token, method, path, body, "en").await
    }

    async fn send_in(
        &self,
        token: &str,
        method: Method,
        path: &str,
        body: impl Into<Body>,
        language: &str,
    ) -> Response {
        let request = Request::builder()
            .method(method)
            .uri(format!("/v1/grocery/{path}"))
            .header(header::AUTHORIZATION, format!("Bearer {token}"))
            .header(header::ACCEPT_LANGUAGE, language)
            .header(header::CONTENT_TYPE, "application/json")
            .body(body.into());
        self.router.clone().oneshot(request.unwrap()).await.unwrap()
    }

    /// The status, and the content if there is any.
    async fn json(&self, token: &str, method: Method, path: &str, body: Value) -> (u16, Value) {
        let body = if body.is_null() {
            String::new()
        } else {
            body.to_string()
        };
        json_of(self.send(token, method, path, body).await).await
    }

    async fn get(&self, token: &str, path: &str) -> (u16, Value) {
        self.json(token, Method::GET, path, Value::Null).await
    }

    async fn add_list(&self, token: &str, name: &str, shared: bool) -> i64 {
        let list = json!({ "name": name, "shared": shared });
        let (status, list) = self.json(token, Method::POST, "lists", list).await;
        assert_eq!(status, 201, "{list}");
        list["id"].as_i64().unwrap()
    }

    async fn changes(&self, token: &str) -> Changes {
        let response = self.send(token, Method::GET, "changes", "").await;
        assert_eq!(response.status(), StatusCode::OK);
        assert_eq!(
            response.headers()[header::CONTENT_TYPE],
            "text/event-stream"
        );
        assert_eq!(response.headers()[header::CACHE_CONTROL], "no-cache");
        let mut changes = Changes(response.into_body().into_data_stream());
        assert_eq!(changes.next().await.unwrap(), ": listening\n\n");
        changes
    }
}

async fn json_of(response: Response) -> (u16, Value) {
    let status = response.status().as_u16();
    let content = to_bytes(response.into_body(), usize::MAX).await.unwrap();
    if content.is_empty() {
        return (status, Value::Null);
    }
    let text = String::from_utf8_lossy(&content);
    let json = serde_json::from_str(&text);
    (status, json.unwrap_or_else(|_| Value::from(text)))
}

struct Changes(BodyDataStream);

impl Changes {
    async fn next(&mut self) -> Option<String> {
        let next = timeout(Duration::from_secs(10), self.0.next()).await;
        let part = next.expect("nothing was sent")?.unwrap();
        Some(String::from_utf8(part.to_vec()).unwrap())
    }

    async fn next_change(&mut self) -> Option<String> {
        let next_change = async {
            loop {
                let next = self.next().await?;
                if next != ": keep-alive\n\n" {
                    return Some(next);
                }
            }
        };
        let next = timeout(Duration::from_secs(10), next_change).await;
        next.expect("only keep-alives were sent")
    }
}

fn error(status: u16, code: &str, message: &str) -> (u16, Value) {
    let errors = json!([{ "code": code, "severity": "error", "message": message }]);
    (status, json!({ "errors": errors }))
}

fn not_found() -> (u16, Value) {
    error(
        404,
        "api.not_found",
        "This does not exist, or you cannot see it.",
    )
}

#[tokio::test]
async fn module_5_module_9_users_can_use_everything_that_is_not_for_administrators() {
    let test = Test::new().await;
    let mut offered = Vec::new();
    for (method, path) in &test.endpoints {
        let example = example(path);
        let status = send(&test.router, method, &example, None).await.status();
        assert_eq!(status, StatusCode::UNAUTHORIZED, "{method} {path}");
        let status = send(&test.router, method, &example, Some("Bearer user"))
            .await
            .status();
        if status != StatusCode::FORBIDDEN {
            offered.push((method.clone(), path.clone()));
        }
    }
    let mut expected = test.grocery_endpoints();
    assert!(expected.len() >= 20);
    let session = "/v1/session".to_string();
    expected.extend([(Method::GET, session.clone()), (Method::DELETE, session)]);
    expected.push((Method::GET, "/v1/settings".to_string()));
    expected.push((Method::POST, "/v1/session/app".to_string()));
    expected.push((Method::POST, "/v1/session/app/code".to_string()));
    expected.push((Method::GET, "/v1/session/app/code".to_string()));
    let sorted = |mut endpoints: Vec<(Method, String)>| {
        endpoints.sort_by_key(|(method, path)| (path.clone(), method.to_string()));
        endpoints
    };
    assert_eq!(sorted(offered), sorted(expected));
}

#[tokio::test]
async fn module_8_no_list_can_be_used_while_the_module_is_off() {
    let test = Test::new().await;
    test.is_on.store(false, Ordering::SeqCst);
    for (method, path) in test.grocery_endpoints() {
        let response = send(&test.router, &method, &example(&path), Some("Bearer user")).await;
        let message = "An administrator has turned this off.";
        let expected = error(409, "api.module_off", message);
        assert_eq!(json_of(response).await, expected, "{method} {path}");
        let responses = &test.openapi["paths"][&path][method.as_str().to_lowercase()]["responses"];
        let content = &responses["409"]["content"];
        assert!(content["application/json"].is_object(), "{method} {path}");
    }
}

#[tokio::test]
async fn lists_items_and_categories_can_be_used() {
    let test = Test::new().await;
    let (get, post, put, delete) = (Method::GET, Method::POST, Method::PUT, Method::DELETE);

    // Everybody has a list, in the own language.
    let german = test
        .send_in(BEN, get.clone(), "lists?limit=1", "", "de-DE,de;q=0.9")
        .await;
    let (status, lists) = json_of(german).await;
    assert_eq!(
        (status, &lists["items"][0]["name"]),
        (200, &json!("Meine Einkäufe"))
    );
    let expected = json!({ "offset": 0, "limit": 1, "total": 1 });
    assert_eq!(lists["pagination"], expected);

    let list = test.add_list(ANNA, "Food", false).await;
    let path = format!("lists/{list}");
    let change = json!({ "name": "Party", "shared": true, "icon": "🎉" });
    let (status, changed) = test.json(ANNA, put.clone(), &path, change).await;
    assert_eq!((status, &changed["icon"]), (200, &json!("🎉")));
    assert_eq!(test.get(ANNA, &path).await, (200, changed));

    let categories = format!("{path}/categories");
    let ids = async || -> Vec<i64> {
        let (status, page) = test.get(ANNA, &categories).await;
        assert_eq!(status, 200);
        let items = page["items"].as_array().unwrap();
        items
            .iter()
            .map(|category| category["id"].as_i64().unwrap())
            .collect()
    };
    let ice = json!({ "name": "Ice", "icon": "🍦" });
    let (status, category) = test
        .json(ANNA, post.clone(), &categories, ice.clone())
        .await;
    assert_eq!(status, 201, "{category}");
    let mut order = ids().await;
    assert_eq!(category["id"], *order.last().unwrap());
    order.reverse();
    let ordered = json!({ "ids": order });
    let (status, _) = test
        .json(ANNA, put.clone(), &format!("{categories}/order"), ordered)
        .await;
    assert_eq!((status, ids().await), (200, order.clone()));
    let one = format!("{categories}/{}", order[0]);
    let renamed = json!({ "name": "Ice cream", "icon": "🍦" });
    let (status, changed) = test.json(ANNA, put.clone(), &one, renamed).await;
    assert_eq!((status, &changed["name"]), (200, &json!("Ice cream")));

    let new = json!({ "listId": list, "name": "Vanilla ice", "amount": 1.5, "unit": "l" });
    let (status, item) = test.json(BEN, post.clone(), "items", new).await;
    assert_eq!((status, &item["amount"]), (201, &json!(1.5)));
    assert_eq!(item["categoryId"], Value::Null);
    assert!(item.get("checkedAt").is_none());
    let path = format!("items/{}", item["id"]);
    let category = json!({ "categoryId": order[0] });
    let (status, _) = test
        .json(BEN, put.clone(), &format!("{path}/category"), category)
        .await;
    assert_eq!(status, 200);
    let values = json!({ "name": "Vanilla ice", "categoryId": order[0] });
    let (status, changed) = test.json(BEN, put, &path, values).await;
    assert_eq!((status, &changed["amount"]), (200, &Value::Null));
    assert_eq!(test.get(ANNA, &path).await, (200, changed));

    let items = async |query: &str| {
        let (status, page) = test.get(ANNA, &format!("lists/{list}/items{query}")).await;
        assert_eq!(status, 200);
        page["pagination"]["total"].as_i64().unwrap()
    };
    assert_eq!(items("").await, 1);
    let (status, bought) = test
        .json(ANNA, post, &format!("{path}/check"), Value::Null)
        .await;
    assert!(status == 200 && bought["checkedAt"].is_string());
    assert_eq!((items("").await, items("?checked=true").await), (0, 1));
    assert_eq!(items("?checked=yes").await, 0);

    let suggestions = format!("lists/{list}/suggestions");
    let (status, found) = test
        .get(BEN, &format!("{suggestions}?text=vani&limit=5"))
        .await;
    assert_eq!((status, &found["pagination"]["total"]), (200, &json!(1)));
    let (_, found) = test.get(BEN, &format!("{suggestions}?text=milk")).await;
    assert_eq!(found["items"], json!([]));
    let (_, found) = test.get(BEN, &suggestions).await;
    let suggestion = format!("{suggestions}/{}", found["items"][0]["id"]);
    for path in [&suggestion, &one, &format!("lists/{list}")] {
        let deleted = test.json(ANNA, delete.clone(), path, Value::Null).await;
        assert_eq!(deleted, (204, Value::Null), "{path}");
        assert_eq!(
            test.json(ANNA, delete.clone(), path, Value::Null).await,
            not_found()
        );
    }
    let deleted = test.json(ANNA, delete, &path, Value::Null).await;
    assert_eq!(deleted, not_found());
}

/// LIST-2
#[tokio::test]
async fn list_2_private_lists_of_others_do_not_exist() {
    let test = Test::new().await;
    let list = test.add_list(ANNA, "Gifts", false).await;
    let new = json!({ "listId": list, "name": "Book" });
    let (_, item) = test.json(ANNA, Method::POST, "items", new.clone()).await;
    let (_, categories) = test.get(ANNA, &format!("lists/{list}/categories")).await;
    let category = categories["items"][0]["id"].clone();
    let bodies = [
        ("lists/{id}", json!({ "name": "A" })),
        ("lists/{id}/categories", json!({ "name": "A" })),
        ("lists/{id}/categories/order", json!({ "ids": [] })),
        ("lists/{id}/categories/{categoryId}", json!({ "name": "A" })),
        ("items/{id}", json!({ "name": "A" })),
        ("items/{id}/category", json!({ "categoryId": null })),
        ("items/{id}/photo", json!({ "fileId": 1 })),
    ];
    let mut checked = 0;
    for (method, template) in test.grocery_endpoints() {
        let template = template.strip_prefix("/v1/grocery/").unwrap();
        if !template.contains("{id}") {
            continue;
        }
        let id = if template.starts_with("items") {
            &item["id"]
        } else {
            &json!(list)
        };
        let path = template.replace("{id}", &id.to_string());
        let path = path.replace("{categoryId}", &category.to_string());
        let path = path.replace("{suggestionId}", "1").replace("{fileId}", "1");
        let body = bodies.iter().find(|(path, _)| *path == template);
        let body = body.map_or(Value::Null, |(_, body)| body.clone());
        // Also the administrator does not see them.
        for token in [BEN, TOKEN] {
            let answer = test.json(token, method.clone(), &path, body.clone()).await;
            assert_eq!(answer, not_found(), "{method} {path}");
        }
        checked += 1;
    }
    assert!(checked == 22, "{checked}");
    let (status, unknown) = test.json(BEN, Method::POST, "items", new).await;
    assert_eq!(
        (status, &unknown["errors"][0]["code"]),
        (422, &json!("grocery.unknown_list"))
    );
    assert_eq!(
        test.get(ANNA, &format!("items/{}", item["id"])).await,
        (200, item)
    );
}

#[tokio::test]
async fn api_3_api_4_errors_have_codes_and_the_language_of_the_request() {
    let test = Test::new().await;
    let list = test.add_list(ANNA, "Food", true).await;
    let path = format!("lists/{list}");
    let (post, put) = (Method::POST, Method::PUT);
    for (token, method, path, body, status, code) in [
        (
            ANNA,
            &post,
            "lists",
            json!({ "name": "Food" }),
            409,
            "grocery.list_exists",
        ),
        (
            ANNA,
            &post,
            "lists",
            json!({ "name": " " }),
            400,
            "grocery.invalid_list_name",
        ),
        (
            ANNA,
            &post,
            "lists",
            json!({}),
            400,
            "api.malformed_request",
        ),
        (
            ANNA,
            &post,
            "lists",
            json!({ "name": "A", "owner": BEN }),
            400,
            "api.malformed_request",
        ),
        (
            BEN,
            &put,
            &path,
            json!({ "name": "Food", "shared": false }),
            403,
            "grocery.only_owner_shares",
        ),
    ] {
        let (found, answer) = test.json(token, method.clone(), path, body).await;
        assert_eq!(found, status, "{answer}");
        assert_eq!(answer["errors"][0]["code"], code);
    }
    // API-5: also what does not exist.
    let wrong = json!({ "listId": list, "name": "", "amount": -1, "categoryId": 0 });
    let (status, answer) = test.json(ANNA, Method::POST, "items", wrong.clone()).await;
    let fields = |answer: &Value| -> Vec<Value> {
        let errors = answer["errors"].as_array().unwrap().iter();
        errors.map(|error| error["field"].clone()).collect()
    };
    assert_eq!(status, 400);
    assert_eq!(fields(&answer), ["name", "amount", "categoryId"]);
    let new = json!({ "listId": list, "name": "Milk" });
    let (_, item) = test.json(ANNA, Method::POST, "items", new).await;
    let path = format!("items/{}", item["id"]);
    let wrong = json!({ "name": "", "categoryId": 0 });
    let (status, answer) = test.json(ANNA, Method::PUT, &path, wrong.clone()).await;
    assert_eq!(
        (status, fields(&answer)),
        (400, vec![json!("name"), json!("categoryId")])
    );
    assert_eq!(
        test.json(ANNA, Method::PUT, "items/0", wrong).await,
        not_found()
    );

    let (status, answer) = test.get(ANNA, "lists?offset=-1&limit=101").await;
    let codes: Vec<_> = answer["errors"]
        .as_array()
        .unwrap()
        .iter()
        .map(|e| &e["code"])
        .collect();
    assert_eq!(status, 400);
    assert_eq!(codes, ["api.invalid_offset", "api.invalid_limit"]);
    for query in [
        "offset=a",
        "limit=0",
        "limit=a",
        "limit=1&limit=2",
        "offset=9223372036854775808",
    ] {
        assert_eq!(
            test.get(ANNA, &format!("lists?{query}")).await.0,
            400,
            "{query}"
        );
    }
    for path in [
        "lists/a",
        "lists/99999999999999999999",
        "lists/%FF",
        "lists/1.0",
        "items/x",
    ] {
        assert_eq!(test.get(ANNA, path).await, not_found(), "{path}");
    }

    let german = test.send_in(ANNA, Method::GET, "lists/0", "", "de").await;
    let (_, german) = json_of(german).await;
    assert_ne!(german, not_found().1);
    assert_eq!(german["errors"][0]["code"], "api.not_found");

    let answer = json_of(test.send(ANNA, Method::POST, "lists", "{").await).await;
    assert_eq!(answer.1["errors"][0]["code"], "api.malformed_request");
    assert_eq!(answer.0, 400);
    let large = test
        .send(ANNA, Method::POST, "lists", " ".repeat(3 * 1024 * 1024))
        .await;
    let answer = json_of(large).await;
    assert_eq!(answer.1["errors"][0]["code"], "api.too_large_request");
    assert_eq!(answer.0, 413);
    let request = Request::post("/v1/grocery/lists")
        .header(header::AUTHORIZATION, format!("Bearer {ANNA}"))
        .body(Body::from(r#"{"name":"A"}"#));
    let response = test.router.clone().oneshot(request.unwrap()).await.unwrap();
    assert_eq!(json_of(response).await.0, 415);
}

/// The smallest image that is accepted.
const PIXEL: &[u8] =
    b"GIF89a\x01\0\x01\0\x80\0\0\0\0\0\xFF\xFF\xFF\x2C\0\0\0\0\x01\0\x01\0\0\x02\x02\x44\x01\0;";

#[tokio::test]
async fn grocery_4_photos_can_be_uploaded_and_seen() {
    let test = Test::new().await;
    let upload = async |content: &[u8]| {
        json_of(
            test.send(ANNA, Method::POST, "files", content.to_vec())
                .await,
        )
        .await
    };
    let (status, photo) = upload(PIXEL).await;
    assert_eq!(status, 201, "{photo}");
    assert_eq!(
        (&photo["contentType"], &photo["size"]),
        (&json!("image/gif"), &json!(PIXEL.len()))
    );
    let id = &photo["id"];
    assert_eq!(photo["url"], format!("/v1/grocery/files/{id}"));
    assert_eq!(
        photo["thumbnailUrl"],
        format!("/v1/grocery/files/{id}/thumbnail")
    );

    let list = test.add_list(ANNA, "Food", true).await;
    let new = json!({ "listId": list, "name": "Milk" });
    let (_, item) = test.json(ANNA, Method::POST, "items", new).await;
    let of_item = format!("items/{}/photo", item["id"]);
    let set = async |token| {
        test.json(token, Method::PUT, &of_item, json!({ "fileId": id }))
            .await
    };
    let (status, error) = set(BEN).await;
    assert_eq!(
        (status, &error["errors"][0]["code"]),
        (422, &json!("grocery.not_a_photo"))
    );
    let (status, item) = set(ANNA).await;
    assert_eq!((status, &item["photoId"]), (200, id));

    let own = format!("files/{id}");
    let (thumbnail, photo) = (format!("{own}/thumbnail"), format!("{of_item}/{id}"));
    let (large, small) = (format!("{photo}?size=2000"), format!("{photo}?size=1"));
    for (token, path, content_type) in [
        (ANNA, &own, "image/gif"),
        (ANNA, &thumbnail, "image/jpeg"),
        (BEN, &photo, "image/gif"),
        (BEN, &large, "image/gif"),
        (BEN, &small, "image/jpeg"),
    ] {
        let response = test.send(token, Method::GET, path, "").await;
        assert_eq!(response.status(), StatusCode::OK, "{path}");
        let headers = response.headers().clone();
        assert_eq!(headers[header::CONTENT_TYPE], content_type, "{path}");
        assert_eq!(headers[header::X_CONTENT_TYPE_OPTIONS], "nosniff");
        let caching = "private, max-age=31536000, immutable";
        assert_eq!(headers[header::CACHE_CONTROL], caching);
        let content = to_bytes(response.into_body(), usize::MAX).await.unwrap();
        assert_eq!(headers[header::CONTENT_LENGTH], content.len().to_string());
        assert_eq!(content == PIXEL, content_type == "image/gif", "{path}");
    }
    for path in [&own, &thumbnail] {
        assert_eq!(test.get(BEN, path).await, not_found());
        assert_eq!(test.get(TOKEN, path).await, not_found());
    }
    for size in ["0", "-1", "a", ""] {
        let (status, error) = test.get(ANNA, &format!("{photo}?size={size}")).await;
        let code = &error["errors"][0]["code"];
        assert_eq!((status, code), (400, &json!("api.invalid_size")));
    }
    let removed = test.json(BEN, Method::DELETE, &of_item, Value::Null).await;
    assert_eq!(removed, (204, Value::Null));
    assert_eq!(test.get(BEN, &photo).await, not_found());

    let max = 10 * 1024 * 1024;
    for (content, status, code) in [
        (b"text".to_vec(), 415, "unsupported_type"),
        ([PIXEL, &vec![0; max]].concat(), 413, "photo_too_large"),
    ] {
        let (found, error) = upload(&content).await;
        let code = format!("grocery.{code}");
        assert_eq!((found, &error["errors"][0]["code"]), (status, &json!(code)));
    }
    // Larger than what other requests can have.
    let (status, _) = upload(&[PIXEL, &vec![0; max - PIXEL.len()]].concat()).await;
    assert_eq!(status, 201);
}

#[tokio::test]
async fn list_3_changes_are_sent_to_those_who_see_the_list() {
    let test = Test::new().await;
    let mut anna = test.changes(ANNA).await;
    let mut ben = test.changes(BEN).await;
    let private = test.add_list(ANNA, "Gifts", false).await;
    let shared = test.add_list(ANNA, "Food", true).await;
    let event = |list: i64| Some(format!("event: changed\ndata: {{\"listId\":{list}}}\n\n"));
    assert_eq!(anna.next_change().await, event(private));
    assert_eq!(anna.next_change().await, event(shared));
    assert_eq!(ben.next_change().await, event(shared));
}

#[tokio::test]
async fn list_4_only_administrators_change_the_owner() {
    let test = Test::new().await;
    let list = test.add_list(ANNA, "Food", true).await;
    let path = format!("admin/lists/{list}/owner");
    let owner = json!({ "owner": "ben@example.org" });
    let (status, _) = test.json(BEN, Method::PUT, &path, owner.clone()).await;
    assert_eq!(status, 403);
    let expected = error(
        409,
        "grocery.owner_exists",
        "The owner of this list still exists, or was deleted less than an hour ago.",
    );
    assert_eq!(test.json(TOKEN, Method::PUT, &path, owner).await, expected);
}

#[tokio::test]
async fn a_client_that_gets_no_changes_stays_connected() {
    let test = Test::new().await;
    let mut changes = test.changes(ANNA).await;
    for _ in 0..3 {
        assert_eq!(changes.next().await.unwrap(), ": keep-alive\n\n");
    }
}

#[tokio::test]
async fn module_8_changes_end_when_the_module_is_turned_off() {
    let test = Test::new().await;
    let mut changes = test.changes(ANNA).await;
    test.is_on.store(false, Ordering::SeqCst);
    assert_eq!(changes.next_change().await, None);
}

#[tokio::test]
async fn module_9_changes_end_with_the_session() {
    let test = Test::new().await;
    const CARL: &str = "user-carl-who-logs-out";
    let mut changes = test.changes(CARL).await;
    let mut others = test.changes(ANNA).await;
    let log_out = format!("Bearer {CARL}");
    let response = send(&test.router, &Method::DELETE, "/v1/session", Some(&log_out)).await;
    assert_eq!(response.status(), StatusCode::NO_CONTENT);
    // Not even the change that comes right after it.
    test.add_list(ANNA, "Food", true).await;
    assert_eq!(changes.next_change().await, None);
    assert!(others.next_change().await.is_some());
}

#[tokio::test]
async fn module_9_changes_end_if_the_token_belongs_to_another_user() {
    let test = Test::new().await;
    const DORA: &str = "user-dora-who-is-replaced";
    let mut changes = test.changes(DORA).await;
    REPLACED.lock().unwrap().push(DORA.as_bytes().to_vec());
    test.add_list(ANNA, "Food", true).await;
    assert_eq!(changes.next_change().await, None);
}

/// What clients of the old API can rely on. The file has the old description, only with the new paths.
#[tokio::test]
async fn the_api_is_the_same_as_the_old_one() {
    let old: Value = serde_json::from_str(include_str!("old_grocery_api.json")).unwrap();
    let test = Test::new().await;
    let mut compared = 0;
    for (path, methods) in old.as_object().unwrap() {
        for (method, old) in methods.as_object().unwrap() {
            let place = format!("{method} {path}");
            let new = &test.openapi["paths"][path][method];
            assert!(new.is_object(), "{place}");
            let no_parameters = Vec::new();
            let parameters = new["parameters"].as_array().unwrap_or(&no_parameters);
            let parameters = parameters.iter().map(|parameter| {
                let (kind, required) = (&parameter["schema"]["type"], &parameter["required"]);
                let required = required.as_bool().unwrap_or(false);
                json!([parameter["name"], parameter["in"], kind, required])
            });
            assert_eq!(old["parameters"], parameters.collect::<Value>(), "{place}");
            let components = &test.openapi["components"]["schemas"];
            for (kind, schema) in old["request"].as_object().unwrap() {
                let new = &new["requestBody"]["content"][kind]["schema"];
                compare(schema, new, components, Side::Request, &place);
            }
            for (status, contents) in old["responses"].as_object().unwrap() {
                // Only for recordings, which can not be uploaded anymore.
                if path.ends_with("/discover/items") && status == "400" {
                    continue;
                }
                let new = &new["responses"][status];
                assert!(new.is_object(), "{place} {status}");
                for (kind, schema) in contents.as_object().unwrap() {
                    let new = &new["content"][kind]["schema"];
                    compare(
                        schema,
                        new,
                        components,
                        Side::Response,
                        &format!("{place} {status}"),
                    );
                }
            }
            compared += 1;
        }
    }
    assert_eq!(compared, 28);
}

#[derive(Clone, Copy, PartialEq)]
enum Side {
    Request,
    Response,
}

/// The old description did not say which properties can be null, and which ones are always sent.
fn compare(old: &Value, new: &Value, components: &Value, side: Side, place: &str) {
    let resolve = |schema: &Value| match schema["$ref"].as_str() {
        Some(reference) => components[reference.rsplit('/').next().unwrap()].clone(),
        None => schema.clone(),
    };
    let mut new = resolve(new);
    if let Some(parts) = new["anyOf"].as_array() {
        let part = parts.iter().find(|part| part["type"] != "null").unwrap();
        new = resolve(part);
    }
    let kind = |schema: &Value| match &schema["type"] {
        Value::Array(kinds) => kinds.iter().find(|kind| *kind != "null").cloned(),
        kind => Some(kind.clone()),
    };
    assert_eq!(kind(old), kind(&new), "{place}: {old} {new}");
    if let Some(items) = old.get("items") {
        compare(
            items,
            &new["items"],
            components,
            side,
            &format!("{place}[]"),
        );
    }
    let Some(properties) = old["properties"].as_object() else {
        return;
    };
    let required = |schema: &Value| -> Vec<String> {
        let names = schema["required"].as_array().into_iter().flatten();
        names
            .map(|name| name.as_str().unwrap().to_string())
            .collect()
    };
    let (old_required, new_required) = (required(old), required(&new));
    for name in &old_required {
        assert!(new_required.contains(name), "{place}: {name}");
    }
    if side == Side::Request {
        assert_eq!(old_required.len(), new_required.len(), "{place}");
    }
    let names = |schema: &Value| -> Vec<String> {
        let mut names: Vec<_> = schema["properties"]
            .as_object()
            .unwrap()
            .keys()
            .cloned()
            .collect();
        // New, only sent if it is true (LIST-4).
        names.retain(|name| name != "ownerDeleted");
        // New, clients can ignore them (API-2).
        names.retain(|name| name != "severity" && name != "field");
        if place.contains("suggestions") {
            // New, because the photo belongs to a suggestion (GROCERY-3).
            names.retain(|name| name != "photoId");
        }
        names.sort();
        names
    };
    assert_eq!(names(old), names(&new), "{place}");
    for (name, schema) in properties {
        let place = format!("{place}.{name}");
        compare(schema, &new["properties"][name], components, side, &place);
    }
}

#[tokio::test]
async fn grocery_7_the_items_of_a_photo_can_be_found() {
    const PHOTO: &[u8] = b"GIF89a\x01\0\x01\0\x80\0\0\0\0\0\xFF\xFF\xFF\x2C\0\0\0\0\x01\0\x01\0\0\x02\x02\x44\x01\0;";
    let test = Test::new().await;
    let (status, photo) = json_of(test.send(ANNA, Method::POST, "files", PHOTO).await).await;
    assert_eq!(status, 201, "{photo}");
    let path = format!("files/{}/discover/items", photo["id"]);
    let discover = async |token| test.json(token, Method::POST, &path, Value::Null).await;
    let code = |(status, answer): (u16, Value)| (status, answer["errors"][0]["code"].clone());
    let features = |is_on: bool| json!({ "discoverItems": is_on, "aiConfigured": is_on });

    assert_eq!(code(discover(ANNA).await), (409, json!("grocery.ai_off")));
    assert_eq!(test.get(ANNA, "features").await, (200, features(false)));
    *test.ai.0.lock().unwrap() = Some(OpenRouterError::NoKey);
    assert_eq!(
        code(discover(ANNA).await),
        (409, json!("grocery.no_api_key"))
    );
    *test.ai.0.lock().unwrap() = Some(OpenRouterError::NotReachable);
    assert_eq!(
        code(discover(ANNA).await),
        (502, json!("grocery.discovery_failed"))
    );
    *test.ai.0.lock().unwrap() = None;
    assert_eq!(test.get(ANNA, "features").await, (200, features(true)));
    // Each user turns it on for themselves, and the admin token can not.
    for token in [BEN, TOKEN] {
        let expected = json!({ "discoverItems": false, "aiConfigured": true });
        assert_eq!(test.get(token, "features").await, (200, expected));
        let photo = json_of(test.send(token, Method::POST, "files", PHOTO).await)
            .await
            .1;
        let path = format!("files/{}/discover/items", photo["id"]);
        let answer = test.json(token, Method::POST, &path, Value::Null).await;
        assert_eq!(code(answer), (409, json!("grocery.ai_off_for_user")));
    }
    let salt = json!({ "name": "Salz" });
    let items = json!({ "items": [{ "name": "Mehl", "amount": 250.5, "unit": "g" }, salt] });
    assert_eq!(discover(ANNA).await, (200, items));
    assert_eq!(discover(BEN).await, not_found());
    for _ in 0..28 {
        assert_eq!(discover(ANNA).await.0, 200);
    }
    assert_eq!(
        code(discover(ANNA).await),
        (429, json!("grocery.too_many_discoveries"))
    );
}
