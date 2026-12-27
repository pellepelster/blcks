//! All endpoints below `/v1`.

mod health;
mod key_value;
mod login;

use std::sync::Arc;

use axum::http::{Method, StatusCode};
use blcks_authentication::Permission;

use crate::ApiModule;
use crate::gate::{Endpoint, LoginEndpoint};

type ApiError = (StatusCode, String);

/// All endpoints of the API that need a token, below `/v1`.
pub(crate) fn endpoints() -> Vec<Endpoint<Arc<ApiModule>>> {
    use Permission::{DataRead, DataWrite, HealthRead};
    vec![
        Endpoint::new(Method::GET, "/status", HealthRead, health::status),
        Endpoint::new(Method::GET, "/health", HealthRead, health::cluster_health),
        Endpoint::new(
            Method::GET,
            "/health/{module}",
            HealthRead,
            health::module_health,
        ),
        Endpoint::new(Method::GET, "/kv/{key}", DataRead, key_value::read),
        Endpoint::new(Method::PUT, "/kv/{key}", DataWrite, key_value::write),
        Endpoint::new(Method::DELETE, "/kv/{key}", DataWrite, key_value::delete),
    ]
}

/// The only endpoints that can be used without a token (MODULE-7), below `/v1`.
pub(crate) fn login_endpoints() -> Vec<LoginEndpoint<Arc<ApiModule>>> {
    vec![
        LoginEndpoint::new(Method::GET, "/logins", login::list),
        LoginEndpoint::new(Method::POST, "/logins/{id}/begin", login::begin),
        LoginEndpoint::new(Method::POST, "/logins/{id}/complete", login::complete),
    ]
}
