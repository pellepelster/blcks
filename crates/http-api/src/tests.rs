//! Checks the protection of all endpoints, also of those that are added later.

use std::collections::{BTreeMap, BTreeSet};
use std::fs;
use std::future::pending;
use std::net::IpAddr;
use std::path::Path;
use std::sync::Mutex;
use std::time::Duration;

use aide::transform::TransformOperation;
use async_trait::async_trait;
use axum::Extension;
use axum::body::{Body, to_bytes};
use axum::http::{Method, Request, StatusCode, header};
use axum::response::Response;
use blcks_authentication::{
    AuthenticationModule, LoginAnswer, LoginError, LoginField, LoginProgress, LoginStep, Token,
};
use blcks_core::Registry;
use blcks_encryption::Secret;
use blcks_encryption::envelope::StorageKey;
use blcks_endpoint::{Endpoint, Permission, Principal, Role};
use blcks_module::{ConfigurationSource, EnabledSetting, ModuleSettings};
use blcks_module::{
    ControllerDataDirectory, Health, HealthStatus, ModuleGroup, ModuleId, ModuleType,
};
use blcks_module_cluster::testing;
use blcks_module_users::UsersModule;
use blcks_problem::{Problem, Text};
use blcks_settings::{Setting, SettingType, Settings};
use schemars::{Schema, SchemaGenerator};
use serde_json::{Value, json};
use tempfile::TempDir;
use tower::ServiceExt;

use axum::extract::connect_info::MockConnectInfo;

use super::*;
use crate::gate::ProtectedEndpoint;

mod grocery;

/// The status and the codes, with their fields.
fn codes(status: StatusCode, content: &Value) -> (u16, Vec<(String, Option<String>)>) {
    let text = |value: &Value| value.as_str().map(str::to_string);
    let errors = content["errors"].as_array().expect("it has no errors");
    let codes = errors.iter().map(|error| {
        assert!(!error["message"].as_str().unwrap().is_empty());
        assert!(error["severity"] == "error" || error["severity"] == "warning");
        (text(&error["code"]).unwrap(), text(&error["field"]))
    });
    (status.as_u16(), codes.collect())
}

fn one(status: u16, code: &str, field: Option<&str>) -> (u16, Vec<(String, Option<String>)>) {
    (status, vec![(code.to_string(), field.map(str::to_string))])
}

const TOKEN: &str = "0123456789abcdef0123456789abcdef";

const LOGIN: Option<ModuleGroup> = Some(blcks_authentication::LOGIN);

/// Accepts only one token, which is also its password.
#[derive(Clone, Copy)]
struct TestModule {
    module_type: &'static str,
    id: Option<&'static str>,
    group: Option<ModuleGroup>,
    token: &'static str,
    settings: bool,
    endpoints: bool,
    source: Option<&'static dyn ConfigurationSource>,
}

const TEST: TestModule = TestModule {
    module_type: "test",
    id: None,
    group: LOGIN,
    token: TOKEN,
    settings: false,
    endpoints: false,
    source: None,
};

static ON: EnabledSetting = EnabledSetting::new("On", "On.", false);
static KEY: Setting = Setting::new(
    "key",
    "Key",
    "A key.",
    SettingType::Text {
        default: "",
        max_length: 10,
        secret: true,
    },
);
static CONFIGURATION: ModuleSettings = ModuleSettings {
    description: "A test.",
    settings: &[&KEY],
};

static NEEDED: Text = Text::new("test.needed", "The key is needed.", "").of_field("key");
static AGAIN: Text = Text::new("test.again", "Try again.", "");
static SHORT: Text = Text::new("test.short", "The key is short.", "").of_field("key");

static AI: Setting = Setting::new(
    "ai",
    "AI",
    "Use it.",
    SettingType::Switch { default: false },
);
static USER_SETTINGS: ModuleSettings = ModuleSettings {
    description: "For you.",
    settings: &[&AI],
};

/// The health only works as long as the registry exists.
async fn api_with(
    directory: &TempDir,
    with_ui: bool,
    modules: &[TestModule],
) -> Result<(Api, Registry), BoxError> {
    api_of(start(directory, modules).await, with_ui)
}

fn api_of(
    Started {
        cluster,
        settings,
        registry,
        logins,
    }: Started,
    with_ui: bool,
) -> Result<(Api, Registry), BoxError> {
    let api = Api::new(&cluster, &settings, &registry, logins, with_ui)?;
    Ok((api, registry))
}

fn users_of(cluster: &RaftClusterModule) -> Arc<UsersModule> {
    Arc::new(UsersModule::new(cluster))
}

/// What an API needs.
struct Started {
    cluster: Arc<RaftClusterModule>,
    settings: Arc<SettingsModule>,
    registry: Registry,
    logins: Authenticator,
}

async fn start(directory: &TempDir, modules: &[TestModule]) -> Started {
    let mut registry = Registry::default();
    let cluster = testing::start_node(directory.path(), registry.health()).await;
    let cluster = registry.start(cluster, pending()).await.unwrap();
    let settings = SettingsModule::new(&cluster);
    let settings = registry.start(settings, pending()).await.unwrap();
    let users = UsersModule::new(&cluster);
    registry.start(users, pending()).await.unwrap();
    let mut logins: Vec<Arc<dyn AuthenticationModule>> = Vec::new();
    for module in modules {
        let mut module = *module;
        if module.settings {
            let source = settings.of(module.module_type(), module.id(), Some(&ON));
            module.source = Some(Box::leak(Box::new(source)));
        }
        let started = registry.start(module, pending()).await.unwrap();
        if module.group == LOGIN {
            logins.push(started);
        }
    }
    let logins = Authenticator::new(logins).unwrap();
    Started {
        cluster,
        settings,
        registry,
        logins,
    }
}

async fn api(directory: &TempDir, with_ui: bool) -> Api {
    let api = api_with(directory, with_ui, &[TEST]).await;
    api.unwrap().0
}

#[async_trait]
impl Module for TestModule {
    fn module_type(&self) -> ModuleType {
        ModuleType::new(self.module_type)
    }

    fn id(&self) -> Option<ModuleId> {
        self.id.map(ModuleId::new)
    }

    fn group(&self) -> Option<ModuleGroup> {
        self.group
    }

    fn name(&self) -> &'static str {
        self.id.unwrap_or(self.module_type)
    }

    async fn health(&self) -> Health {
        Health::new(HealthStatus::Healthy, ())
    }

    fn health_schema(&self, generator: &mut SchemaGenerator) -> Schema {
        generator.subschema_for::<()>()
    }

    fn endpoints(self: Arc<Self>) -> Vec<Endpoint> {
        if !self.endpoints {
            return Vec::new();
        }
        let endpoint = |path| {
            fn describe(operation: TransformOperation<'_>) -> TransformOperation<'_> {
                operation.summary("Test")
            }
            let handler = async || "works";
            Endpoint::new(Method::GET, path, Permission::OwnSession, handler, describe)
        };
        ["/a", "/{b}/c"].map(endpoint).into()
    }

    fn configuration(&self) -> Option<&'static ModuleSettings> {
        self.settings.then_some(&CONFIGURATION)
    }

    fn user_settings(&self) -> Option<&'static ModuleSettings> {
        self.settings.then_some(&USER_SETTINGS)
    }

    fn enabled_setting(&self) -> Option<&'static EnabledSetting> {
        self.settings.then_some(&ON)
    }

    fn configuration_source(&self) -> Option<&dyn ConfigurationSource> {
        self.source
    }

    async fn check_configuration(&self, old: &Settings, new: &Settings) -> Vec<Problem> {
        if ON.is_on(new) && !ON.is_on(old) && new.text(&KEY).is_empty() {
            return vec![Problem::from(&NEEDED), (&AGAIN).into()];
        }
        // Only an example of a warning, nothing is wrong with it.
        let is_short = new.text(&KEY) == "short";
        is_short
            .then(|| Problem::warning(&SHORT))
            .into_iter()
            .collect()
    }
}

#[async_trait]
impl AuthenticationModule for TestModule {
    async fn begin_login(&self) -> Result<LoginStep, LoginError> {
        Ok(LoginStep::form(Vec::new()))
    }

    async fn complete_login(
        &self,
        _: IpAddr,
        answer: LoginAnswer,
    ) -> Result<LoginProgress, LoginError> {
        let password = answer.get("password").ok_or(LoginError::Rejected)?;
        if password == "next" {
            let code = LoginField {
                name: "code".to_string(),
                label: "Code".to_string(),
                secret: false,
            };
            return Ok(LoginProgress::Next(LoginStep::Form {
                message: Some("one more".to_string()),
                fields: vec![code],
                state: Some("a".to_string()),
            }));
        }
        self.authenticate(password.as_bytes()).await?;
        Ok(LoginProgress::Finished(Token {
            value: password.to_string().into(),
            expires_in: Some(Duration::from_secs(60)),
        }))
    }

    async fn authenticate(&self, token: &[u8]) -> Result<Principal, LoginError> {
        match token {
            b"unavailable" => Err(LoginError::Unavailable),
            _ if token == self.token.as_bytes() => Ok(principal(Role::Admin)),
            b"user" => Ok(principal(Role::User)),
            _ => {
                let name = token.strip_prefix(b"user-").ok_or(LoginError::Rejected)?;
                if REPLACED
                    .lock()
                    .unwrap()
                    .iter()
                    .any(|replaced| replaced == token)
                {
                    return Ok(principal(Role::User));
                }
                if ENDED.lock().unwrap().iter().any(|ended| ended == token) {
                    return Err(LoginError::Rejected);
                }
                let mut principal = principal(Role::User);
                principal.name = String::from_utf8_lossy(name).to_string();
                principal.id = principal.name.clone();
                Ok(principal)
            }
        }
    }

    async fn start_app_session(&self, token: &[u8]) -> Result<Token, LoginError> {
        match token {
            b"user" => Ok(Token {
                value: "app".to_string().into(),
                expires_in: None,
            }),
            b"user-without-users" => Err(LoginError::Unavailable),
            _ => Err(LoginError::Rejected),
        }
    }

    async fn end_session(&self, token: &[u8]) -> Result<(), LoginError> {
        if token == b"user-not-ended" {
            return Err(LoginError::Unavailable);
        }
        ENDED.lock().unwrap().push(token.to_vec());
        Ok(())
    }
}

/// Sessions that ended. Only those of tokens like `user-<name>` can.
/// Tokens that belong to another user now.
static REPLACED: std::sync::Mutex<Vec<Vec<u8>>> = std::sync::Mutex::new(Vec::new());
static ENDED: Mutex<Vec<Vec<u8>>> = Mutex::new(Vec::new());

fn principal(role: Role) -> Principal {
    Principal {
        id: "test".to_string(),
        name: "Test".to_string(),
        role,
        shared: role == Role::Admin,
    }
}

/// All requests come from the same client.
fn router(api: Api) -> Router {
    let client = SocketAddr::from(([127, 0, 0, 1], 1234));
    super::router(api).layer(MockConnectInfo(client))
}

async fn log_in(router: &Router, password: &str) -> Response {
    log_in_at(router, "/v1/login/test/complete", password).await
}

async fn log_in_at(router: &Router, path: &str, password: &str) -> Response {
    let request = Request::post(path)
        .header(header::CONTENT_TYPE, "application/json")
        .body(Body::from(json!({ "password": password }).to_string()));
    router.clone().oneshot(request.unwrap()).await.unwrap()
}

async fn content(response: Response) -> Value {
    let content = to_bytes(response.into_body(), usize::MAX).await.unwrap();
    serde_json::from_slice(&content).unwrap()
}

async fn send(router: &Router, method: &Method, path: &str, header: Option<&str>) -> Response {
    let mut request = Request::builder().method(method).uri(path);
    if let Some(header) = header {
        request = request.header(header::AUTHORIZATION, header);
    }
    let request = request.body(Body::empty()).unwrap();
    router.clone().oneshot(request).await.unwrap()
}

/// Replaces the parameters, their values do not matter.
fn example(path: &str) -> String {
    path.replace(['{', '}'], "")
}

#[tokio::test]
async fn everything_below_v1_needs_a_token() {
    for with_ui in [false, true] {
        let directory = TempDir::new().unwrap();
        let api = api(&directory, with_ui).await;
        let mut requests: Vec<_> = (api.endpoints.protected)
            .iter()
            .map(|ProtectedEndpoint { endpoint, .. }| {
                (
                    endpoint.method.clone(),
                    format!("/v1{}", example(&endpoint.path)),
                )
            })
            .collect();
        let router = router(api);
        // No endpoints, or not with this method.
        for path in [
            "/v1",
            "/v1/unknown",
            "/v1/unknown.js",
            "/v1/cluster/admin/kv/a/b",
        ] {
            requests.push((Method::GET, path.to_string()));
        }
        requests.push((Method::HEAD, "/v1/cluster/admin/status".to_string()));
        requests.push((Method::POST, "/v1/cluster/admin/status".to_string()));

        // Not part of the protected router, but there is nothing to protect.
        let status = send(&router, &Method::GET, "/v1/", None).await.status();
        assert_eq!(status, StatusCode::NOT_FOUND);

        let accepted = format!("Bearer {TOKEN}");
        let lower_case = format!("bearer {TOKEN}");
        let wrong = format!("Bearer {TOKEN}0");
        let basic = format!("Basic {TOKEN}");
        for (method, path) in requests {
            for header in [
                None,
                Some(""),
                Some("Bearer "),
                Some(TOKEN),
                Some(&wrong),
                Some(&basic),
            ] {
                let response = send(&router, &method, &path, header).await;
                assert_eq!(
                    response.status(),
                    StatusCode::UNAUTHORIZED,
                    "{method} {path}"
                );
                assert_eq!(response.headers()[header::WWW_AUTHENTICATE], "Bearer");
            }
            let status = send(&router, &method, &path, Some(&accepted))
                .await
                .status();
            assert_ne!(status, StatusCode::UNAUTHORIZED, "{method} {path}");
            let other = send(&router, &method, &path, Some(&lower_case)).await;
            assert_eq!(other.status(), status, "{method} {path}");
            // The admin token can not make the session of an app (SECURITY-1).
            let is_forbidden = method == Method::POST && path.starts_with("/v1/session/app");
            let forbidden = status == StatusCode::FORBIDDEN;
            assert_eq!(forbidden, is_forbidden, "{method} {path}");
        }
        let status =
            async |method, path| send(&router, &method, path, Some(&accepted)).await.status();
        assert_eq!(
            status(Method::GET, "/v1/cluster/admin/status").await,
            StatusCode::OK
        );
        assert_eq!(
            status(Method::GET, "/v1/unknown").await,
            StatusCode::NOT_FOUND
        );
        assert_eq!(
            status(Method::POST, "/v1/cluster/admin/status").await,
            StatusCode::METHOD_NOT_ALLOWED
        );
    }
}

/// Also for errors that do not come from an endpoint, and in the language of the request.
#[tokio::test]
async fn api_1_api_4_all_errors_have_the_same_form() {
    let directory = TempDir::new().unwrap();
    let api = api(&directory, true).await;
    let endpoints: Vec<_> = (api.endpoints.protected.iter())
        .map(|ProtectedEndpoint { endpoint, .. }| {
            (endpoint.method.clone(), example(&endpoint.path))
        })
        .collect();
    let router = router(api);
    let send =
        async |method: &Method, path: &str, token: &str, content_type: &str, body: &'static str| {
            let request = Request::builder()
                .method(method)
                .uri(format!("/v1{path}"))
                .header(header::AUTHORIZATION, format!("Bearer {token}"))
                .header(header::ACCEPT_LANGUAGE, "de")
                .header(header::CONTENT_TYPE, content_type)
                .body(Body::from(body));
            let response = router.clone().oneshot(request.unwrap()).await.unwrap();
            let headers = response.headers().clone();
            let (status, content) = (response.status(), content(response).await);
            assert_eq!(headers[header::CONTENT_TYPE], "application/json");
            let message = content["errors"][0]["message"].to_string();
            (codes(status, &content), message)
        };
    let json = "application/json";
    for (method, path) in &endpoints {
        let (found, message) = send(method, path, "wrong", json, "").await;
        assert_eq!(found, one(401, "api.unauthorized", None), "{method} {path}");
        assert!(message.contains("nicht angemeldet"), "{message}");
        let (found, _) = send(method, path, "unavailable", json, "").await;
        assert_eq!(found, one(503, "api.unavailable", None), "{method} {path}");
        if path.contains("/admin") {
            let (found, _) = send(method, path, "user", json, "").await;
            assert_eq!(found, one(403, "api.forbidden", None), "{method} {path}");
        }
    }
    const USERS: &str = "/users/admin/accounts";
    let (get, post) = (Method::GET, Method::POST);
    for (method, path, content_type, body, status, code) in [
        (&get, "", json, "", 404, "not_found"),
        (&get, "/", json, "", 404, "not_found"),
        (&get, "/unknown", json, "", 404, "not_found"),
        (
            &get,
            "/cluster/admin/kv/unknown",
            json,
            "",
            404,
            "not_found",
        ),
        (
            &post,
            "/cluster/admin/status",
            json,
            "",
            405,
            "method_not_allowed",
        ),
        (&post, USERS, json, "{", 400, "malformed_request"),
        (&post, USERS, json, "{}", 400, "malformed_request"),
        (&post, USERS, "text/plain", "{}", 415, "unsupported_type"),
        (&post, "/session/app", json, "", 403, "no_app_session"),
        (&post, "/logins/app", json, "[]", 400, "malformed_request"),
        (
            &get,
            "/cluster/admin/kv/%FF",
            json,
            "",
            400,
            "malformed_request",
        ),
    ] {
        let (found, _) = send(method, path, TOKEN, content_type, body).await;
        assert_eq!(
            found,
            one(status, &format!("api.{code}"), None),
            "{method} {path} {body}"
        );
    }
}

/// In `openapi.json`, which has all modules. The details of the health belong to the modules (API-11).
#[test]
fn api_12_the_names_of_the_types_say_their_direction() {
    fn collect(value: &Value, schemas: &Value, names: &mut BTreeSet<String>) {
        match value {
            Value::Array(values) => values
                .iter()
                .for_each(|value| collect(value, schemas, names)),
            Value::Object(values) => {
                for (key, value) in values {
                    let name = value.as_str().filter(|_| key == "$ref");
                    let name = name.map(|name| name.rsplit('/').next().unwrap());
                    if let Some(name) = name
                        && names.insert(name.to_string())
                    {
                        collect(&schemas[name], schemas, names);
                    } else if key != "details" {
                        collect(value, schemas, names);
                    }
                }
            }
            _ => {}
        }
    }
    let openapi: Value = serde_json::from_str(include_str!("../../../openapi.json")).unwrap();
    let (mut received, mut sent) = (BTreeSet::new(), BTreeSet::new());
    for path in openapi["paths"].as_object().unwrap().values() {
        for operation in path.as_object().unwrap().values() {
            let schemas = &openapi["components"]["schemas"];
            collect(&operation["requestBody"], schemas, &mut received);
            collect(&operation["responses"], schemas, &mut sent);
        }
    }
    assert!(received.contains("UserRequest") && sent.contains("UserResponse"));
    for name in received {
        assert!(name.ends_with("Request"), "{name}");
    }
    sent.remove("ApiErrorMessage");
    for name in sent {
        assert!(name.ends_with("Response"), "{name}");
    }
}

#[test]
fn code_2_all_types_of_the_api_are_in_a_model_module() {
    fn check(directory: &Path) -> usize {
        let mut found = 0;
        for entry in fs::read_dir(directory).unwrap() {
            let path = entry.unwrap().path();
            if path.is_dir() {
                found += check(&path);
                continue;
            }
            let content = fs::read_to_string(&path).unwrap();
            let is_model = path.file_name().unwrap() == "model.rs";
            let has_json = |attribute: &str| {
                let names = ["Serialize", "Deserialize", "JsonSchema"];
                names.iter().any(|name| attribute.contains(name))
            };
            // Everything up to the name of the type, which has a derive.
            for part in content.split("#[derive(").skip(1) {
                let (derived, rest) = part.split_once(")]").unwrap();
                if !has_json(derived) {
                    continue;
                }
                assert!(is_model, "{path:?}: {derived}");
                let mut words = rest.split([' ', '\n', '<', '(', '{']);
                words.find(|word| ["struct", "enum"].contains(word));
                let name = words.next().unwrap();
                let is_named = name.ends_with("Request") || name.ends_with("Response");
                assert!(is_named || name == "ApiErrorMessage", "{path:?}: {name}");
                found += 1;
            }
        }
        found
    }
    let crates = Path::new(env!("CARGO_MANIFEST_DIR")).join("..");
    assert!(check(&crates.join("http-api/src")) > 10);
    assert!(check(&crates.join("endpoint/src")) > 0);
    // Outside of `api`, a module can only have the types that it stores or that its health has (API-11).
    let mut with_api = 0;
    for modules in ["modules", "security/modules"] {
        for module in fs::read_dir(crates.join(modules)).unwrap() {
            let api = module.unwrap().path().join("src/api");
            if api.exists() {
                assert!(check(&api) > 0, "{api:?}");
                with_api += 1;
            }
        }
    }
    assert!(with_api >= 3);
}

/// So nothing is accessible if the authentication is missing by mistake.
#[tokio::test]
async fn each_endpoint_needs_a_principal() {
    let directory = TempDir::new().unwrap();
    let api = api(&directory, false).await;
    let endpoints = api.endpoints.protected;
    let unauthenticated = gate::check_permissions(endpoints.clone()).with_state(api.state);
    let authenticated = unauthenticated
        .clone()
        .layer(Extension(principal(Role::Admin)));
    for ProtectedEndpoint { endpoint, .. } in endpoints {
        let (method, path) = (&endpoint.method, example(&endpoint.path));
        let status = send(&unauthenticated, method, &path, None).await.status();
        assert_eq!(status, StatusCode::UNAUTHORIZED, "{method} {path}");
        let status = send(&authenticated, method, &path, None).await.status();
        assert_ne!(status, StatusCode::UNAUTHORIZED, "{method} {path}");
        // Only the session of an app needs a token that has one (SECURITY-1).
        let is_forbidden = *method == Method::POST && path.starts_with("/session/app");
        let forbidden = status == StatusCode::FORBIDDEN;
        assert_eq!(forbidden, is_forbidden, "{method} {path}");
    }
}

#[tokio::test]
async fn only_logins_need_no_token() {
    let directory = TempDir::new().unwrap();
    let api = api(&directory, false).await;
    let public = api.endpoints.public.clone();
    let paths: Vec<_> = public.iter().map(|endpoint| &endpoint.path).collect();
    assert_eq!(
        paths,
        [
            "/logins",
            "/logins/app",
            "/login/test/begin",
            "/login/test/complete"
        ]
    );

    let router = router(api);
    for endpoint in &public {
        let path = format!("/v1{}", endpoint.path);
        let status = send(&router, &endpoint.method, &path, None).await.status();
        assert_ne!(status, StatusCode::UNAUTHORIZED, "{path}");
    }
    for path in [
        "/v1/logins/",
        "/v1/login",
        "/v1/login/test",
        "/v1/login/test/other",
        "/v1/login/other/begin",
    ] {
        let status = send(&router, &Method::GET, path, None).await.status();
        assert_eq!(status, StatusCode::UNAUTHORIZED, "{path}");
    }
}

const FIRST: TestModule = TestModule {
    id: Some("first"),
    ..TEST
};

const SECOND: TestModule = TestModule {
    id: Some("second"),
    token: "second-token",
    ..TEST
};

#[tokio::test]
async fn module_5_all_paths_name_their_module() {
    let directory = TempDir::new().unwrap();
    let other = TestModule {
        module_type: "other",
        group: None,
        settings: true,
        ..SECOND
    };
    let (api, _registry) = (api_with(&directory, false, &[FIRST, SECOND, other]).await).unwrap();
    let endpoints = &api.endpoints;
    let protected = endpoints.protected.iter();
    let protected = protected.map(|protected| &protected.endpoint.path);
    let public = endpoints.public.iter().map(|endpoint| &endpoint.path);
    let mut paths: Vec<_> = protected.chain(public).cloned().collect();
    paths.sort();
    paths.dedup();
    let expected = [
        // The only ones without a module.
        "/admin/configuration",
        "/admin/health",
        "/cluster/admin/health",
        "/cluster/admin/kv/{key}",
        "/cluster/admin/status",
        "/login/test/first/admin/health",
        "/login/test/first/begin",
        "/login/test/first/complete",
        "/login/test/second/admin/health",
        "/login/test/second/begin",
        "/login/test/second/complete",
        "/logins",
        "/logins/app",
        "/module-settings/admin/health",
        "/other/second/admin/configuration",
        "/other/second/admin/health",
        "/other/second/settings",
        "/session",
        "/session/app",
        "/session/app/code",
        "/settings",
        "/users/admin/accounts",
        "/users/admin/accounts/{id}",
        "/users/admin/accounts/{id}/sign-out",
        "/users/admin/health",
    ];
    assert_eq!(paths, expected);

    let router = router(api);
    let accepted = format!("Bearer {TOKEN}");
    let get = async |path: &str| send(&router, &Method::GET, path, Some(&accepted)).await;
    let list = content(get("/v1/logins").await).await;
    assert_eq!(list[1]["path"], "login/test/second");
    // Each module answers at its own path.
    for (path, module) in [("login/test/first", FIRST), ("login/test/second", SECOND)] {
        let health = content(get(&format!("/v1/{path}/admin/health")).await).await;
        assert_eq!(health["name"], module.name());
        for token in [FIRST.token, SECOND.token] {
            let response = log_in_at(&router, &format!("/v1/{path}/complete"), token).await;
            let accepted = response.status() == StatusCode::OK;
            assert_eq!(accepted, token == module.token, "{path} {token}");
        }
    }
    for path in [
        "/v1/status",
        "/v1/kv/a",
        "/v1/health",
        "/v1/cluster/status",
        "/v1/admin/cluster/status",
        "/v1/logins/test/begin",
        "/v1/test/health",
        "/v1/cluster/default/admin/status",
    ] {
        assert_eq!(get(path).await.status(), StatusCode::NOT_FOUND, "{path}");
    }
}

#[tokio::test]
async fn module_5_module_8_rejects_modules_that_the_api_can_not_offer() {
    let plain = TestModule {
        group: None,
        ..TEST
    };
    let of_type = |module_type| TestModule {
        module_type,
        ..plain
    };
    let in_group = |group| TestModule {
        group: Some(ModuleGroup::new(group)),
        ..plain
    };
    let with_id = |id| TestModule {
        id: Some(id),
        ..TEST
    };
    for (modules, message) in [
        (vec![of_type("admin")], "the type of the module admin"),
        (vec![of_type("settings")], "the type of the module settings"),
        (vec![of_type("logins")], "the type of the module logins"),
        (vec![of_type("login"), TEST], "the type of the module login"),
        (vec![in_group("admin")], "the group of the module test"),
        (vec![in_group("cluster")], "the type of the module cluster"),
        (vec![with_id("admin")], "the ID of the module test.admin"),
        (vec![with_id("begin")], "the ID of the module test.begin"),
        (vec![with_id("begin")], "the ID of the module test.begin"),
    ] {
        let directory = TempDir::new().unwrap();
        let error = api_with(&directory, false, &modules).await.err();
        let error = error.expect(message).to_string();
        assert!(error.starts_with(message), "{error}");
    }
}

#[tokio::test]
async fn a_login_returns_a_token() {
    let directory = TempDir::new().unwrap();
    let router = router(api(&directory, false).await);
    let response = send(&router, &Method::GET, "/v1/logins", None).await;
    let expected = json!([{ "id": "test", "path": "login/test", "name": "test" }]);
    assert_eq!(content(response).await, expected);
    let response = send(&router, &Method::POST, "/v1/login/test/begin", None).await;
    let expected = json!({ "type": "form", "message": null, "fields": [], "state": null });
    assert_eq!(content(response).await, expected);

    let response = log_in(&router, TOKEN).await;
    assert_eq!(response.status(), StatusCode::OK);
    assert_eq!(response.headers()[header::CACHE_CONTROL], "no-store");
    let expected = json!({ "token": TOKEN, "expires_in_seconds": 60 });
    assert_eq!(content(response).await, expected);

    let response = log_in(&router, "next").await;
    assert_eq!(response.status(), StatusCode::OK);
    assert_eq!(response.headers()[header::CACHE_CONTROL], "no-store");
    let fields = json!([{ "name": "code", "label": "Code", "secret": false }]);
    let expected = json!({ "type": "form", "message": "one more", "fields": fields, "state": "a" });
    assert_eq!(content(response).await, expected);
}

#[tokio::test]
async fn failed_logins_get_no_token() {
    let directory = TempDir::new().unwrap();
    let router = router(api(&directory, false).await);
    let status = log_in(&router, "unavailable").await.status();
    assert_eq!(status, StatusCode::SERVICE_UNAVAILABLE);
    let status = log_in(&router, &"a".repeat(20_000)).await.status();
    assert_eq!(status, StatusCode::PAYLOAD_TOO_LARGE);
    let limited = loop {
        let response = log_in(&router, "wrong").await;
        if response.status() != StatusCode::UNAUTHORIZED {
            break response;
        }
        let found = codes(response.status(), &content(response).await);
        assert_eq!(found, one(401, "api.login_rejected", None));
    };
    assert_eq!(limited.status(), StatusCode::TOO_MANY_REQUESTS);
    let seconds: u64 = limited.headers()[header::RETRY_AFTER]
        .to_str()
        .unwrap()
        .parse()
        .unwrap();
    assert!((1..=60).contains(&seconds));
}

#[tokio::test]
async fn tells_if_a_session_could_not_be_ended_everywhere() {
    let directory = TempDir::new().unwrap();
    let router = router(api(&directory, false).await);
    for (token, expected) in [("user-ended", 204), ("user-not-ended", 503)] {
        let header = format!("Bearer {token}");
        let response = send(&router, &Method::DELETE, "/v1/session", Some(&header)).await;
        assert_eq!(response.status(), expected, "{token}");
    }
}

#[tokio::test]
async fn is_unavailable_if_the_token_can_not_be_checked() {
    let directory = TempDir::new().unwrap();
    let router = router(api(&directory, false).await);
    let header = Some("Bearer unavailable");
    let response = send(&router, &Method::GET, "/v1/cluster/admin/status", header).await;
    assert_eq!(response.status(), StatusCode::SERVICE_UNAVAILABLE);
}

#[tokio::test]
async fn values_can_be_changed_and_read() {
    let directory = TempDir::new().unwrap();
    let router = router(api(&directory, false).await);
    let request = async |method: Method, value: &'static str| {
        let request = Request::builder()
            .method(method)
            .uri("/v1/cluster/admin/kv/a%2Fb")
            .header(header::AUTHORIZATION, format!("Bearer {TOKEN}"))
            .body(Body::from(value));
        let response = router.clone().oneshot(request.unwrap()).await.unwrap();
        let status = response.status();
        let content = to_bytes(response.into_body(), usize::MAX).await.unwrap();
        (status, String::from_utf8(content.to_vec()).unwrap())
    };
    assert_eq!(request(Method::GET, "").await.0, StatusCode::NOT_FOUND);
    let mut attempts = 0;
    // There is no leader at first.
    while request(Method::PUT, "1").await.0 != StatusCode::NO_CONTENT {
        attempts += 1;
        assert!(attempts < 100);
        tokio::time::sleep(Duration::from_millis(100)).await;
    }
    let found = (StatusCode::OK, "1".to_string());
    assert_eq!(request(Method::GET, "").await, found);
    // The second time, there is nothing to delete.
    for _ in 0..2 {
        let status = request(Method::DELETE, "").await.0;
        assert_eq!(status, StatusCode::NO_CONTENT);
        assert_eq!(request(Method::GET, "").await.0, StatusCode::NOT_FOUND);
    }
}

#[tokio::test]
async fn rejects_values_that_can_not_be_stored() {
    const LIMIT: usize = 2 * 1024 * 1024;
    let directory = TempDir::new().unwrap();
    let router = router(api(&directory, false).await);
    let write = async |value: Vec<u8>| {
        let request = Request::builder()
            .method(Method::PUT)
            .uri("/v1/cluster/admin/kv/a")
            .header(header::AUTHORIZATION, format!("Bearer {TOKEN}"))
            .body(Body::from(value));
        let response = router.clone().oneshot(request.unwrap()).await.unwrap();
        response.status()
    };
    let mut attempts = 0;
    // There is no leader at first.
    while write(vec![b'x'; LIMIT]).await != StatusCode::NO_CONTENT {
        attempts += 1;
        assert!(attempts < 100);
        tokio::time::sleep(Duration::from_millis(100)).await;
    }
    assert_eq!(
        write(vec![b'x'; LIMIT + 1]).await,
        StatusCode::PAYLOAD_TOO_LARGE
    );
    assert_eq!(write(vec![0xff]).await, StatusCode::BAD_REQUEST);
}

/// Looks at the dependencies of all crates, because a library is needed to serve HTTP.
#[test]
fn only_this_crate_serves_http_and_only_modules_with_endpoints_use_axum() {
    let lock = concat!(env!("CARGO_MANIFEST_DIR"), "/../../Cargo.lock");
    let lock = std::fs::read_to_string(lock).unwrap();
    let servers = [
        "axum",
        "actix-web",
        "hyper",
        "hyper-util",
        "poem",
        "rocket",
        "salvo",
        "tide",
        "tiny_http",
        "warp",
    ];
    let mut found = Vec::new();
    for package in lock.split("[[package]]") {
        let name = package.split('"').nth(1).unwrap_or_default();
        let Some((_, dependencies)) = package.split_once("dependencies = [") else {
            continue;
        };
        // The version follows if there are several ones.
        let dependencies = dependencies.split('"').filter_map(|d| d.split(' ').next());
        for dependency in dependencies.filter(|d| name.starts_with("blcks-") && servers.contains(d))
        {
            found.push((name, dependency));
        }
    }
    let expected = [
        // Only describe endpoints.
        ("blcks-endpoint", "axum"),
        ("blcks-http-api", "axum"),
        // Only serves the connections for axum.
        ("blcks-http-api", "hyper"),
        ("blcks-http-api", "hyper-util"),
        // Only sends requests.
        ("blcks-module-acme", "hyper-util"),
        // Only have endpoints (API-11).
        ("blcks-module-cluster", "axum"),
        ("blcks-module-grocery", "axum"),
        ("blcks-module-users", "axum"),
    ];
    assert_eq!(found, expected);
}

#[tokio::test]
async fn all_responses_have_protective_headers() {
    let accepted = format!("Bearer {TOKEN}");
    for with_ui in [false, true] {
        let directory = TempDir::new().unwrap();
        let router = router(api(&directory, with_ui).await);
        for (method, path, header) in [
            (Method::GET, "/", None),
            (Method::GET, "/status", None),
            (Method::GET, "/missing.js", None),
            (Method::GET, "/v1/logins", None),
            (Method::GET, "/v1/cluster/admin/status", None),
            (
                Method::GET,
                "/v1/cluster/admin/status",
                Some(accepted.as_str()),
            ),
            (
                Method::POST,
                "/v1/cluster/admin/status",
                Some(accepted.as_str()),
            ),
            (Method::GET, "/v1/unknown", Some(accepted.as_str())),
        ] {
            let response = send(&router, &method, path, header).await;
            let value = |name: &str| response.headers()[name].to_str().unwrap();
            let policy = value("content-security-policy");
            for part in ["default-src 'none'", "frame-ancestors 'none'"] {
                assert!(policy.contains(part), "{path}: {policy}");
            }
            assert!(!policy.contains("unsafe"), "{policy}");
            assert_eq!(value("x-frame-options"), "DENY", "{path}");
            assert_eq!(value("x-content-type-options"), "nosniff", "{path}");
            assert_eq!(value("referrer-policy"), "no-referrer", "{path}");
        }
    }
}

#[tokio::test]
async fn openapi_describes_all_endpoints_and_their_tokens() {
    let directory = TempDir::new().unwrap();
    let api = api(&directory, true).await;
    let openapi: Value = serde_json::from_str(&api.openapi()).unwrap();
    let mut described = Vec::new();
    for (path, methods) in openapi["paths"].as_object().unwrap() {
        for (method, operation) in methods.as_object().unwrap() {
            let what = format!("{} {path}", method.to_uppercase());
            assert!(operation["summary"].is_string(), "{what}");
            let parameters = operation["parameters"].as_array().map_or(0, Vec::len);
            assert_eq!(parameters, path.matches('{').count(), "{what}");
            let needs_token = operation.get("security") == Some(&json!([{ "token": [] }]));
            described.push((what, needs_token));
        }
    }
    let protected =
        (api.endpoints.protected.iter()).map(|ProtectedEndpoint { endpoint, .. }| {
            (format!("{} /v1{}", endpoint.method, endpoint.path), true)
        });
    let public = (api.endpoints.public.iter())
        .map(|endpoint| (format!("{} /v1{}", endpoint.method, endpoint.path), false));
    let mut expected: Vec<_> = protected.chain(public).collect();
    described.sort();
    expected.sort();
    assert_eq!(described, expected);
}

#[tokio::test]
async fn openapi_describes_the_health_of_each_module() {
    let directory = TempDir::new().unwrap();
    let openapi: Value = serde_json::from_str(&api(&directory, true).await.openapi()).unwrap();
    let schemas = &openapi["components"]["schemas"];
    let modules = &schemas["NodeResponse"]["properties"]["modules"];
    // Other nodes can have modules that this one does not know.
    let any = json!({ "$ref": "#/components/schemas/ModuleHealthResponse" });
    assert_eq!(modules["additionalProperties"], any);
    assert_eq!(modules["properties"].as_object().unwrap().len(), 4);

    let network = json!({ "$ref": "#/components/schemas/NetworkHealth" });
    let nothing = json!({ "type": "null" });
    for (key, path, details) in [
        ("cluster", "/v1/cluster/admin/health", network),
        (
            "users",
            "/v1/users/admin/health",
            json!({ "$ref": "#/components/schemas/UsersDetails" }),
        ),
        ("test", "/v1/login/test/admin/health", nothing.clone()),
        (
            "module-settings",
            "/v1/module-settings/admin/health",
            nothing,
        ),
    ] {
        let name = format!("{key}.ModuleHealthResponse");
        let reference = json!({ "$ref": format!("#/components/schemas/{name}") });
        assert_eq!(modules["properties"][key], reference);
        for status in ["200", "503"] {
            let response = &openapi["paths"][path]["get"]["responses"][status];
            let schema = &response["content"]["application/json"]["schema"];
            let errors = json!({ "$ref": "#/components/schemas/ApiErrorResponse" });
            let either = json!({ "anyOf": [reference, errors] });
            let expected = if status == "503" { &either } else { &reference };
            assert_eq!(schema, expected, "{path} {status}");
        }
        assert_eq!(schemas[&name]["properties"]["details"]["anyOf"][0], details);
    }
    // Always sent, also if it is null.
    let required = schemas["NetworkHealth"]["required"].as_array().unwrap();
    assert!(required.contains(&json!("leader")));
}

#[tokio::test]
async fn module_6_settings_can_be_changed_but_secrets_not_read() {
    let directory = TempDir::new().unwrap();
    let module = TestModule {
        module_type: "other",
        group: None,
        settings: true,
        ..TEST
    };
    let (api, _registry) = api_with(&directory, false, &[TEST, module]).await.unwrap();
    let router = router(api);
    let request = async |method: Method, path: &str, value: Value| {
        let request = Request::builder()
            .method(method)
            .uri(path)
            .header(header::AUTHORIZATION, format!("Bearer {TOKEN}"))
            .header(header::CONTENT_TYPE, "application/json")
            .body(Body::from(value.to_string()));
        let response = router.clone().oneshot(request.unwrap()).await.unwrap();
        let status = response.status();
        let content = to_bytes(response.into_body(), usize::MAX).await.unwrap();
        (status, String::from_utf8(content.to_vec()).unwrap())
    };
    let described = request(Method::GET, "/v1/admin/configuration", Value::Null)
        .await
        .1;
    let expected = json!([{
        "id": "other",
        "path": "other",
        "name": "other",
        "description": "A test.",
        "enabled": {
            "name": "enabled",
            "label": "On",
            "description": "On.",
            "type": "switch",
            "default": false,
        },
        "settings": [
            {
                "name": "key",
                "label": "Key",
                "description": "A key.",
                "type": "text",
                "default": "",
                "max_length": 10,
                "secret": true,
            },
        ],
    }]);
    assert_eq!(serde_json::from_str::<Value>(&described).unwrap(), expected);

    const PATH: &str = "/v1/other/admin/configuration";
    let values = |on: bool, key: bool| {
        // In the order of the response.
        let expected = format!(r#"{{"values":{{"enabled":{on}}},"secrets":{{"key":{key}}}}}"#);
        (StatusCode::OK, expected)
    };
    let change =
        async |values: Value| request(Method::PUT, PATH, json!({ "values": values })).await;
    assert_eq!(
        request(Method::GET, PATH, Value::Null).await,
        values(false, false)
    );
    let mut attempts = 0;
    // There is no leader at first.
    while change(json!({ "key": "k-1" })).await != values(false, true) {
        attempts += 1;
        assert!(attempts < 100);
        tokio::time::sleep(Duration::from_millis(100)).await;
    }
    assert_eq!(change(json!({ "enabled": true })).await, values(true, true));
    assert_eq!(
        request(Method::GET, PATH, Value::Null).await,
        values(true, true)
    );

    // Nothing is changed if something is wrong.
    let invalid = async |values: Value| {
        let (status, text) = change(values).await;
        assert!(!text.contains("k-2"), "{text}");
        codes(status, &serde_json::from_str(&text).unwrap())
    };
    let expected = [
        ("api.setting_not_a_switch", "enabled"),
        ("api.setting_too_long", "key"),
    ];
    let expected = expected.map(|(code, field)| (code.to_string(), Some(field.to_string())));
    let wrong = json!({ "enabled": "k-2", "key": "k-234567890" });
    assert_eq!(invalid(wrong).await, (400, expected.to_vec()));
    let wrong = json!({ "enabled": false, "key": 1 });
    let expected = one(400, "api.setting_not_a_text", Some("key"));
    assert_eq!(invalid(wrong).await, expected);
    let expected = one(400, "api.unknown_setting", Some("other"));
    assert_eq!(invalid(json!({ "other": 1 })).await, expected);
    assert_eq!(
        request(Method::GET, PATH, Value::Null).await,
        values(true, true)
    );
    // The module can reject values that are valid on their own.
    assert_eq!(
        change(json!({ "enabled": false, "key": "" })).await,
        values(false, false)
    );
    let expected = [("test.needed", Some("key")), ("test.again", None)];
    let expected = expected.map(|(code, field)| (code.to_string(), field.map(str::to_string)));
    let found = invalid(json!({ "enabled": true })).await;
    assert_eq!(found, (400, expected.to_vec()));
    // API-5: all other problems too, but not again for the same setting.
    let found = invalid(json!({ "enabled": true, "key": 1 })).await;
    let codes: Vec<_> = found.1.iter().map(|(code, _)| code.as_str()).collect();
    assert_eq!(codes, ["api.setting_not_a_text", "test.again"]);
    // API-6: a warning does not reject the change.
    let (status, text) = change(json!({ "key": "short" })).await;
    let changed: Value = serde_json::from_str(&text).unwrap();
    assert_eq!(
        (status, &changed["secrets"]["key"]),
        (StatusCode::OK, &json!(true))
    );
    let warning = json!([{
        "code": "test.short", "severity": "warning", "message": "The key is short.", "field": "key",
    }]);
    assert_eq!(changed["errors"], warning);
    let unknown = request(Method::PUT, PATH, json!({ "values": {}, "other": 1 })).await;
    assert_eq!(unknown.0, StatusCode::BAD_REQUEST);

    for path in [
        "modules%2Fother%2Fdefault%2Fconfiguration",
        "modules%2Fother%2Fdefault%2Fenabled",
    ] {
        let path = format!("/v1/cluster/admin/kv/{path}");
        for method in [Method::GET, Method::PUT, Method::DELETE] {
            let (status, content) = request(method.clone(), &path, Value::Null).await;
            assert_eq!(status, StatusCode::BAD_REQUEST, "{method} {path}");
            assert!(content.contains("cluster.reserved_key"), "{content}");
        }
    }
}

#[tokio::test]
async fn settings_2_each_user_has_own_settings() {
    let directory = TempDir::new().unwrap();
    let module = TestModule {
        module_type: "other",
        group: None,
        settings: true,
        ..TEST
    };
    let (api, _registry) = api_with(&directory, false, &[TEST, module]).await.unwrap();
    let router = router(api);
    const PATH: &str = "/v1/other/settings";
    let request = async |token: &str, method: Method, path: &str, value: Value| {
        let request = Request::builder()
            .method(method)
            .uri(path)
            .header(header::AUTHORIZATION, format!("Bearer {token}"))
            .header(header::CONTENT_TYPE, "application/json")
            .body(Body::from(json!({ "values": value }).to_string()));
        let response = router.clone().oneshot(request.unwrap()).await.unwrap();
        let status = response.status();
        let content = to_bytes(response.into_body(), usize::MAX).await.unwrap();
        let text = String::from_utf8(content.to_vec()).unwrap();
        (
            status,
            serde_json::from_str(&text).unwrap_or(Value::from(text)),
        )
    };
    let get = async |token, path| request(token, Method::GET, path, Value::Null).await;
    let change = async |token, value| request(token, Method::PUT, PATH, value).await;
    const ANNA: &str = "user-anna";
    const BEN: &str = "user-ben";

    // MODULE-8: nothing about a module that is off.
    let off = one(409, "api.module_off", None);
    let (status, content) = get(ANNA, PATH).await;
    assert_eq!(codes(status, &content), off);
    let (status, content) = change(ANNA, json!({ "ai": true })).await;
    assert_eq!(codes(status, &content), off);
    assert_eq!(get(ANNA, "/v1/settings").await, (StatusCode::OK, json!([])));
    let mut attempts = 0;
    let on = json!({ "enabled": true, "key": "k" });
    // There is no leader at first.
    while request(
        TOKEN,
        Method::PUT,
        "/v1/other/admin/configuration",
        on.clone(),
    )
    .await
    .0 != StatusCode::OK
    {
        attempts += 1;
        assert!(attempts < 100);
        tokio::time::sleep(Duration::from_millis(100)).await;
    }

    let expected = json!([{
        "id": "other",
        "path": "other",
        "name": "other",
        "description": "For you.",
        "settings": [{
            "name": "ai",
            "label": "AI",
            "description": "Use it.",
            "type": "switch",
            "default": false,
        }],
    }]);
    let values = |ai: bool| {
        (
            StatusCode::OK,
            json!({ "values": { "ai": ai }, "secrets": {} }),
        )
    };
    for token in [ANNA, TOKEN] {
        let described = get(token, "/v1/settings").await;
        assert_eq!(described, (StatusCode::OK, expected.clone()));
        assert_eq!(get(token, PATH).await, values(false));
    }
    assert_eq!(change(ANNA, json!({ "ai": true })).await, values(true));
    assert_eq!(get(ANNA, PATH).await, values(true));
    assert_eq!(get(BEN, PATH).await, values(false));
    assert_eq!(change(BEN, json!({})).await, values(false));

    let (status, problem) = change(ANNA, json!({ "ai": 1 })).await;
    let expected = one(400, "api.setting_not_a_switch", Some("ai"));
    assert_eq!(codes(status, &problem), expected);
    // The configuration can not be changed as if it was an own setting.
    for name in ["key", "enabled"] {
        let (status, _) = change(ANNA, json!({ name: true })).await;
        assert_eq!(status, StatusCode::BAD_REQUEST, "{name}");
    }
    // Several people can have the admin token.
    let (status, problem) = change(TOKEN, json!({ "ai": true })).await;
    let expected = one(403, "api.shared_token", None);
    assert_eq!(codes(status, &problem), expected);
    assert_eq!(get(TOKEN, PATH).await, values(false));
    assert_eq!(get(ANNA, PATH).await, values(true));
}

#[tokio::test]
async fn security_1_a_session_starts_the_one_of_an_app() {
    let directory = TempDir::new().unwrap();
    let router = router(api(&directory, false).await);
    let start = async |token: &str| {
        let token = format!("Bearer {token}");
        send(&router, &Method::POST, "/v1/session/app", Some(&token)).await
    };
    let response = start("user").await;
    assert_eq!(response.status(), StatusCode::OK);
    assert_eq!(response.headers()[header::CACHE_CONTROL], "no-store");
    let expected = json!({ "token": "app", "expires_in_seconds": null });
    assert_eq!(content(response).await, expected);
    // The admin token has no session.
    assert_eq!(start(TOKEN).await.status(), StatusCode::FORBIDDEN);
    let status = start("user-without-users").await.status();
    assert_eq!(status, StatusCode::SERVICE_UNAVAILABLE);
}

#[tokio::test]
async fn security_1_an_app_logs_in_once_with_the_code_of_a_user() {
    const CODE: &str = "/v1/session/app/code";
    let directory = TempDir::new().unwrap();
    let router = router(api(&directory, false).await);
    let create = async |token: &str| {
        let token = format!("Bearer {token}");
        send(&router, &Method::POST, CODE, Some(&token)).await
    };
    let status = async || send(&router, &Method::GET, CODE, Some("Bearer user")).await;
    let log_in = async |content: Value| {
        let request = Request::post("/v1/logins/app")
            .header(header::CONTENT_TYPE, "application/json")
            .body(Body::from(content.to_string()));
        router.clone().oneshot(request.unwrap()).await.unwrap()
    };
    assert_eq!(status().await.status(), StatusCode::NOT_FOUND);
    // The admin token has no session.
    assert_eq!(create(TOKEN).await.status(), StatusCode::FORBIDDEN);
    let response = create("user-without-users").await;
    assert_eq!(response.status(), StatusCode::SERVICE_UNAVAILABLE);

    let response = create("user").await;
    assert_eq!(response.headers()[header::CACHE_CONTROL], "no-store");
    let created = content(response).await;
    assert_eq!(created["expires_in_seconds"], 120);
    assert_eq!(content(status().await).await, json!({ "used": false }));
    let login = json!({ "code": created["code"] });
    let response = log_in(json!({ "code": "0" })).await;
    assert_eq!(response.status(), StatusCode::UNAUTHORIZED);
    let response = log_in(login.clone()).await;
    assert_eq!(response.headers()[header::CACHE_CONTROL], "no-store");
    let expected = json!({ "token": "app", "expires_in_seconds": null });
    assert_eq!(content(response).await, expected);
    assert_eq!(content(status().await).await, json!({ "used": true }));
    let response = log_in(login).await;
    assert_eq!(response.status(), StatusCode::UNAUTHORIZED);
    let response = log_in(json!({})).await;
    assert_eq!(response.status(), StatusCode::BAD_REQUEST);
}

#[tokio::test]
async fn module_6_changes_at_the_same_time_do_not_get_lost() {
    let directory = TempDir::new().unwrap();
    let module = TestModule {
        module_type: "other",
        group: None,
        settings: true,
        ..TEST
    };
    let Started {
        cluster,
        settings,
        registry,
        logins,
    } = start(&directory, &[TEST, module]).await;
    let api = Api::new(&cluster, &settings, &registry, logins, false).unwrap();
    let router = router(api);
    let change = async |values: Value| {
        let request = Request::builder()
            .method(Method::PUT)
            .uri("/v1/other/admin/configuration")
            .header(header::AUTHORIZATION, format!("Bearer {TOKEN}"))
            .header(header::CONTENT_TYPE, "application/json")
            .body(Body::from(json!({ "values": values }).to_string()));
        let response = router.clone().oneshot(request.unwrap()).await.unwrap();
        response.status()
    };
    let mut attempts = 0;
    // There is no leader at first.
    while change(json!({ "key": "k" })).await != StatusCode::OK {
        attempts += 1;
        assert!(attempts < 100);
        tokio::time::sleep(Duration::from_millis(100)).await;
    }
    for round in 0..20 {
        let (on, key) = (round % 2 == 0, format!("k-{round}"));
        let both = tokio::join!(
            change(json!({ "enabled": on })),
            change(json!({ "key": key }))
        );
        assert_eq!(both, (StatusCode::OK, StatusCode::OK));
        let module_type = ModuleType::new("other");
        let store = settings.of(module_type, None, Some(&ON));
        let stored = store.get().await.unwrap();
        assert_eq!((ON.is_on(&stored), stored.text(&KEY)), (on, key));
    }
}

#[tokio::test]
async fn module_8_a_module_that_is_off_only_answers_with_its_health_and_settings() {
    let directory = TempDir::new().unwrap();
    let module = TestModule {
        module_type: "other",
        id: Some("second"),
        group: None,
        settings: true,
        endpoints: true,
        ..TEST
    };
    let Started {
        cluster,
        settings,
        registry,
        logins,
    } = start(&directory, &[TEST, module]).await;
    let (module_type, id) = (ModuleType::new("other"), Some(ModuleId::new("second")));
    let store = settings.of(module_type, id, Some(&ON));
    let api = Api::new(&cluster, &settings, &registry, logins, false).unwrap();
    let openapi: Value = serde_json::from_str(&api.openapi()).unwrap();
    let conflict = |path: &str| openapi["paths"][path]["get"]["responses"]["409"].clone();
    let content = &conflict("/v1/other/second/a")["content"];
    let schema = &content["application/json"]["schema"];
    assert_eq!(schema["$ref"], "#/components/schemas/ApiErrorResponse");
    assert!(conflict("/v1/other/second/admin/configuration").is_null());
    let health =
        &openapi["components"]["schemas"]["other.second.ModuleHealthResponse"]["properties"];
    assert_eq!(health["enabled"]["type"], json!(["boolean", "null"]));

    let router = router(api);
    let accepted = format!("Bearer {TOKEN}");
    let get = async |path: &str| {
        let path = format!("/v1/other/second/{path}");
        let response = send(&router, &Method::GET, &path, Some(&accepted)).await;
        let status = response.status();
        let content = to_bytes(response.into_body(), usize::MAX).await.unwrap();
        (status, String::from_utf8(content.to_vec()).unwrap())
    };
    let turn = async |on: bool| {
        let changes = BTreeMap::from([(EnabledSetting::NAME, Some(on.into()))]);
        let mut attempts = 0;
        // There is no leader at first.
        while store.set(&changes).await.is_err() {
            attempts += 1;
            assert!(attempts < 100);
            tokio::time::sleep(Duration::from_millis(100)).await;
        }
    };
    let works = (StatusCode::OK, "works".to_string());
    for on in [false, true, false] {
        turn(on).await;
        for path in ["a", "b/c"] {
            let found = get(path).await;
            if on {
                assert_eq!(found, works);
            } else {
                let content = serde_json::from_str(&found.1).unwrap();
                assert_eq!(codes(found.0, &content), one(409, "api.module_off", None));
            }
        }
        assert_eq!(get("admin/configuration").await.0, StatusCode::OK);
        let (status, health) = get("admin/health").await;
        assert_eq!(status, StatusCode::OK);
        let health: Value = serde_json::from_str(&health).unwrap();
        assert_eq!(health["enabled"], on);
        // Nothing about the module without a token.
        let path = "/v1/other/second/a";
        let status = send(&router, &Method::GET, path, None).await.status();
        assert_eq!(status, StatusCode::UNAUTHORIZED);
    }
    // Any other module can not be turned off.
    let health = send(
        &router,
        &Method::GET,
        "/v1/cluster/admin/health",
        Some(&accepted),
    )
    .await;
    let health = to_bytes(health.into_body(), usize::MAX).await.unwrap();
    let health: Value = serde_json::from_slice(&health).unwrap();
    assert_eq!(health["enabled"], Value::Null);
}

#[tokio::test]
async fn module_4_users_can_be_managed_and_are_not_shown_elsewhere() {
    let directory = TempDir::new().unwrap();
    let (api, registry) = api_with(&directory, false, &[TEST]).await.unwrap();
    let router = router(api);
    let request = async |method: Method, path: &str, value: Value| {
        let request = Request::builder()
            .method(method)
            .uri(path)
            .header(header::AUTHORIZATION, format!("Bearer {TOKEN}"))
            .header(header::CONTENT_TYPE, "application/json")
            .body(Body::from(value.to_string()));
        let response = router.clone().oneshot(request.unwrap()).await.unwrap();
        let status = response.status();
        let content = to_bytes(response.into_body(), usize::MAX).await.unwrap();
        (status, String::from_utf8(content.to_vec()).unwrap())
    };
    const PATH: &str = "/v1/users/admin/accounts";
    let add = async |email: &str, name: &str| {
        request(Method::POST, PATH, json!({ "email": email, "name": name })).await
    };
    let list = async || {
        let (status, content) = request(Method::GET, PATH, Value::Null).await;
        assert_eq!(status, StatusCode::OK);
        serde_json::from_str::<Value>(&content).unwrap()
    };
    assert_eq!(list().await, json!([]));
    let mut attempts = 0;
    // There is no leader at first.
    let user = loop {
        let (status, content) = add("Ada@example.org", "Ada").await;
        if status == StatusCode::CREATED {
            break serde_json::from_str::<Value>(&content).unwrap();
        }
        assert_eq!(status, StatusCode::SERVICE_UNAVAILABLE, "{content}");
        attempts += 1;
        assert!(attempts < 100);
        tokio::time::sleep(Duration::from_millis(100)).await;
    };
    assert_eq!(
        (&user["email"], &user["name"]),
        (&json!("ada@example.org"), &json!("Ada"))
    );
    assert_eq!(list().await, json!([user]));

    for (email, name, expected) in [
        ("ada@example.org", "", StatusCode::CONFLICT),
        ("private", "", StatusCode::BAD_REQUEST),
        ("b@example.org", "private\n2", StatusCode::BAD_REQUEST),
    ] {
        let (status, content) = add(email, name).await;
        assert_eq!(status, expected, "{content}");
        assert!(
            !content.contains("private") && !content.contains('@'),
            "{content}"
        );
    }
    let (status, _) = request(
        Method::POST,
        PATH,
        json!({ "email": "b@example.org", "x": 1 }),
    )
    .await;
    assert_eq!(status, StatusCode::BAD_REQUEST);

    let id = user["id"].as_str().unwrap();
    let key = format!("/v1/cluster/admin/kv/modules%2Fusers%2Fdefault%2Faccounts%2F{id}");
    for method in [Method::GET, Method::PUT, Method::DELETE] {
        let (status, content) = request(method, &key, Value::Null).await;
        assert_eq!(status, StatusCode::BAD_REQUEST, "{content}");
    }
    let health = registry.health().check().await;
    let health = serde_json::to_string(&health).unwrap();
    assert!(
        health.contains(r#""users":1"#) && !health.contains("ada"),
        "{health}"
    );

    let sign_out = async |id: &str| {
        request(Method::POST, &format!("{PATH}/{id}/sign-out"), Value::Null)
            .await
            .0
    };
    assert_eq!(sign_out(id).await, StatusCode::NO_CONTENT);
    assert_eq!(sign_out("unknown").await, StatusCode::NOT_FOUND);
    // How the sessions are ended is not shown.
    assert_eq!(list().await, json!([user]));

    for _ in 0..2 {
        let deleted = request(Method::DELETE, &format!("{PATH}/{id}"), Value::Null).await;
        assert_eq!(deleted, (StatusCode::NO_CONTENT, String::new()));
    }
    assert_eq!(list().await, json!([]));
}

/// Has to be extended if something is offered to users.
#[tokio::test]
async fn module_9_users_can_only_use_what_is_offered_to_them() {
    let directory = TempDir::new().unwrap();
    let settings = TestModule {
        module_type: "other",
        group: None,
        settings: true,
        ..TEST
    };
    let (api, _registry) = api_with(&directory, false, &[TEST, settings])
        .await
        .unwrap();
    let endpoints = api.endpoints.protected.iter();
    let endpoints: Vec<_> = endpoints
        .map(|ProtectedEndpoint { endpoint, .. }| (endpoint.method.clone(), endpoint.path.clone()))
        .collect();
    let router = router(api);
    let mut offered = Vec::new();
    let all = endpoints.clone();
    for (method, path) in endpoints {
        let example = format!("/v1{}", example(&path));
        let status = send(&router, &method, &example, Some("Bearer user"))
            .await
            .status();
        if status != StatusCode::FORBIDDEN {
            offered.push((method, path, status));
        }
    }
    let expected = [
        (Method::GET, "/session", StatusCode::OK),
        (Method::DELETE, "/session", StatusCode::NO_CONTENT),
        (Method::POST, "/session/app", StatusCode::OK),
        (Method::POST, "/session/app/code", StatusCode::OK),
        (Method::GET, "/session/app/code", StatusCode::OK),
        (Method::GET, "/settings", StatusCode::OK),
        // The module is turned off.
        (Method::GET, "/other/settings", StatusCode::CONFLICT),
        (Method::PUT, "/other/settings", StatusCode::CONFLICT),
    ];
    let expected = expected.map(|(method, path, status)| (method, path.to_string(), status));
    assert_eq!(offered, expected);
    // MODULE-5
    assert!(offered.iter().all(|(_, path, _)| !path.contains("admin/")));
    for (_, path) in &all {
        let is_offered = offered.iter().any(|(_, offered, _)| offered == path);
        assert_ne!(
            is_offered,
            path.starts_with("/admin/") || path.contains("/admin/"),
            "{path}"
        );
    }

    for (token, role) in [("user", "user"), (TOKEN, "admin")] {
        let token = format!("Bearer {token}");
        let response = send(&router, &Method::GET, "/v1/session", Some(&token)).await;
        assert_eq!(
            content(response).await,
            json!({ "name": "Test", "role": role, "shared": role == "admin" })
        );
    }
}
