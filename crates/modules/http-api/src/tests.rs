//! Checks the protection of all endpoints, also of those that are added later.

use std::time::Duration;

use async_trait::async_trait;
use axum::Extension;
use axum::body::{Body, to_bytes};
use axum::http::{Request, header};
use axum::response::Response;
use blcks_authentication::{
    AuthenticationModule, LoginAnswer, LoginError, LoginStep, Principal, Role, Token,
};
use blcks_encryption::envelope::StorageKey;
use blcks_encryption::secret::Secret;
use blcks_module::ControllerDataDirectory;
use blcks_module_cluster::storage;
use blcks_raft::PreSharedKey;
use blcks_raft::model::Member;
use tempfile::TempDir;
use tower::ServiceExt;

use super::*;

const TOKEN: &str = "0123456789abcdef0123456789abcdef";

async fn api(directory: &TempDir, with_ui: bool) -> Arc<ApiModule> {
    let secret = Secret::new("fedcba9876543210".repeat(2)).unwrap();
    let directory = ControllerDataDirectory::new(directory.path());
    let storage = storage::open(&directory, &StorageKey::derive(&secret)).unwrap();
    let member = Member {
        node_id: "node".to_string(),
        address: None,
    };
    let (key, health) = (PreSharedKey::derive(&secret), NodeHealth::default());
    let node = (Node::start(storage, key, member, true, health.clone()).await).unwrap();
    let listener = TcpListener::bind(("127.0.0.1", 0)).await.unwrap();
    let authenticator = Authenticator::new(vec![Arc::new(TestModule)]);
    Arc::new(ApiModule::new(
        node,
        health,
        authenticator,
        listener,
        with_ui,
    ))
}

/// Accepts only one token, which is also its password.
struct TestModule;

#[async_trait]
impl Module for TestModule {
    fn id(&self) -> ModuleId {
        ModuleId::new("test")
    }

    fn name(&self) -> &'static str {
        "test"
    }

    async fn health(&self) -> Health {
        Health::new(HealthStatus::Healthy, ())
    }
}

#[async_trait]
impl AuthenticationModule for TestModule {
    async fn begin_login(&self) -> Result<LoginStep, LoginError> {
        Ok(LoginStep::Form { fields: Vec::new() })
    }

    async fn complete_login(&self, answer: LoginAnswer) -> Result<Token, LoginError> {
        let password = answer.get("password").ok_or(LoginError::Rejected)?;
        self.authenticate(password.as_bytes()).await?;
        Ok(Token {
            value: password.to_string().into(),
            expires_in: Some(Duration::from_secs(60)),
        })
    }

    async fn authenticate(&self, token: &[u8]) -> Result<Principal, LoginError> {
        match token {
            b"unavailable" => Err(LoginError::Unavailable),
            _ if token == TOKEN.as_bytes() => Ok(principal()),
            _ => Err(LoginError::Rejected),
        }
    }
}

fn principal() -> Principal {
    Principal {
        id: "test".to_string(),
        role: Role::Admin,
    }
}

async fn log_in(router: &Router, password: &str) -> Response {
    let request = Request::post("/v1/logins/test/complete")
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
async fn module_7_everything_below_v1_needs_a_token() {
    for with_ui in [false, true] {
        let directory = TempDir::new().unwrap();
        let router = router(api(&directory, with_ui).await);
        let mut requests: Vec<_> = endpoints()
            .iter()
            .map(|endpoint| {
                (
                    endpoint.method.clone(),
                    format!("/v1{}", example(endpoint.path)),
                )
            })
            .collect();
        // No endpoints, or not with this method.
        for path in ["/v1", "/v1/unknown", "/v1/unknown.js", "/v1/kv/a/b"] {
            requests.push((Method::GET, path.to_string()));
        }
        requests.push((Method::HEAD, "/v1/status".to_string()));
        requests.push((Method::POST, "/v1/status".to_string()));

        // Not part of the protected router, but there is nothing to protect.
        let status = send(&router, &Method::GET, "/v1/", None).await.status();
        assert_eq!(status, StatusCode::NOT_FOUND);

        let accepted = format!("Bearer {TOKEN}");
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
            assert_ne!(status, StatusCode::FORBIDDEN, "{method} {path}");
        }
        let status =
            async |method, path| send(&router, &method, path, Some(&accepted)).await.status();
        assert_eq!(status(Method::GET, "/v1/status").await, StatusCode::OK);
        assert_eq!(
            status(Method::GET, "/v1/unknown").await,
            StatusCode::NOT_FOUND
        );
        assert_eq!(
            status(Method::POST, "/v1/status").await,
            StatusCode::METHOD_NOT_ALLOWED
        );
    }
}

/// So nothing is accessible if the authentication is missing by mistake.
#[tokio::test]
async fn module_7_each_endpoint_needs_a_principal() {
    let directory = TempDir::new().unwrap();
    let api = api(&directory, false).await;
    let unauthenticated = gate::check_permissions(endpoints()).with_state(api.clone());
    let authenticated = unauthenticated.clone().layer(Extension(principal()));
    for endpoint in endpoints() {
        let (method, path) = (&endpoint.method, example(endpoint.path));
        let status = send(&unauthenticated, method, &path, None).await.status();
        assert_eq!(status, StatusCode::UNAUTHORIZED, "{method} {path}");
        let status = send(&authenticated, method, &path, None).await.status();
        assert_ne!(status, StatusCode::UNAUTHORIZED, "{method} {path}");
        assert_ne!(status, StatusCode::FORBIDDEN, "{method} {path}");
    }
}

#[tokio::test]
async fn module_7_only_logins_need_no_token() {
    let paths = login_endpoints()
        .iter()
        .map(|endpoint| endpoint.path)
        .collect::<Vec<_>>();
    assert_eq!(
        paths,
        ["/logins", "/logins/{id}/begin", "/logins/{id}/complete"]
    );

    let directory = TempDir::new().unwrap();
    let router = router(api(&directory, false).await);
    for endpoint in login_endpoints() {
        let path = format!("/v1{}", example(endpoint.path));
        let status = send(&router, &endpoint.method, &path, None).await.status();
        assert_ne!(status, StatusCode::UNAUTHORIZED, "{path}");
    }
    for path in ["/v1/logins/", "/v1/logins/test", "/v1/logins/test/other"] {
        let status = send(&router, &Method::GET, path, None).await.status();
        assert_eq!(status, StatusCode::UNAUTHORIZED, "{path}");
    }
}

#[tokio::test]
async fn a_login_returns_a_token() {
    let directory = TempDir::new().unwrap();
    let router = router(api(&directory, false).await);
    let response = send(&router, &Method::GET, "/v1/logins", None).await;
    let expected = json!([{ "id": "test", "name": "test" }]);
    assert_eq!(content(response).await, expected);
    let response = send(&router, &Method::POST, "/v1/logins/test/begin", None).await;
    let expected = json!({ "type": "form", "fields": [] });
    assert_eq!(content(response).await, expected);

    let response = log_in(&router, TOKEN).await;
    assert_eq!(response.status(), StatusCode::OK);
    assert_eq!(response.headers()[header::CACHE_CONTROL], "no-store");
    let expected = json!({ "token": TOKEN, "expires_in_seconds": 60 });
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
    let unknown = send(&router, &Method::POST, "/v1/logins/other/begin", None).await;
    assert_eq!(unknown.status(), StatusCode::NOT_FOUND);
    let limited = loop {
        let response = log_in(&router, "wrong").await;
        if response.status() != StatusCode::UNAUTHORIZED {
            break response;
        }
        assert_eq!(to_bytes(response.into_body(), 1).await.unwrap(), "");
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
async fn is_unavailable_if_the_token_can_not_be_checked() {
    let directory = TempDir::new().unwrap();
    let router = router(api(&directory, false).await);
    let header = Some("Bearer unavailable");
    let response = send(&router, &Method::GET, "/v1/status", header).await;
    assert_eq!(response.status(), StatusCode::SERVICE_UNAVAILABLE);
}

#[tokio::test]
async fn values_can_be_changed_and_read() {
    let directory = TempDir::new().unwrap();
    let router = router(api(&directory, false).await);
    let request = async |method: Method, value: &'static str| {
        let request = Request::builder()
            .method(method)
            .uri("/v1/kv/a%2Fb")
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

#[test]
fn tells_why_a_change_was_not_confirmed() {
    for (error, expected) in [
        (WriteError::NoLeader, StatusCode::SERVICE_UNAVAILABLE),
        (WriteError::Unconfirmed, StatusCode::GATEWAY_TIMEOUT),
        (
            WriteError::Failed("reason".to_string()),
            StatusCode::INTERNAL_SERVER_ERROR,
        ),
    ] {
        let text = error.to_string();
        assert_eq!(changed(Err(error)), Err((expected, text)));
    }
}

/// Looks at the dependencies of all crates, because a library is needed to serve HTTP.
#[test]
fn module_8_module_9_only_this_crate_serves_http_and_uses_axum() {
    let lock = concat!(env!("CARGO_MANIFEST_DIR"), "/../../../Cargo.lock");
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
    assert_eq!(found, [("blcks-module-http-api", "axum")]);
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
            (Method::GET, "/v1/status", None),
            (Method::GET, "/v1/status", Some(accepted.as_str())),
            (Method::POST, "/v1/status", Some(accepted.as_str())),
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
