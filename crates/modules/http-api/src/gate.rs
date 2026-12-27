//! Protects all endpoints of the API (MODULE-7). A request first has to be authenticated, and then
//! needs the permission of the endpoint. Only the endpoints to log in are an exception.

use std::sync::Arc;

use axum::Router;
use axum::extract::{DefaultBodyLimit, Request, State};
use axum::handler::Handler;
use axum::http::{HeaderValue, Method, StatusCode, header};
use axum::middleware::{self, Next};
use axum::response::{IntoResponse, Response};
use axum::routing::{MethodFilter, MethodRouter, on};
use blcks_authentication::{Authenticator, LoginError, Permission, Principal};

/// Everybody can send answers to a login, so they are smaller than what is usually allowed.
const MAX_LOGIN_SIZE: usize = 16 * 1024;

/// Can not be created without the permission it needs.
pub(crate) struct Endpoint<S> {
    /// Only the tests need it, the handler already contains it.
    #[cfg(test)]
    pub(crate) method: Method,
    pub(crate) path: &'static str,
    pub(crate) permission: Permission,
    handler: MethodRouter<S>,
}

impl<S: Clone + Send + Sync + 'static> Endpoint<S> {
    /// Panics if the method can not be used for endpoints.
    pub(crate) fn new<T: 'static>(
        method: Method,
        path: &'static str,
        permission: Permission,
        handler: impl Handler<T, S>,
    ) -> Self {
        Self {
            handler: handle(&method, handler),
            #[cfg(test)]
            method,
            path,
            permission,
        }
    }
}

/// Can be used without a token, so it must only be used to log in (MODULE-7).
pub(crate) struct LoginEndpoint<S> {
    /// Only the tests need it, the handler already contains it.
    #[cfg(test)]
    pub(crate) method: Method,
    pub(crate) path: &'static str,
    handler: MethodRouter<S>,
}

impl<S: Clone + Send + Sync + 'static> LoginEndpoint<S> {
    /// Panics if the method can not be used for endpoints.
    pub(crate) fn new<T: 'static>(
        method: Method,
        path: &'static str,
        handler: impl Handler<T, S>,
    ) -> Self {
        Self {
            handler: handle(&method, handler),
            #[cfg(test)]
            method,
            path,
        }
    }
}

fn handle<T: 'static, S: Clone + Send + Sync + 'static>(
    method: &Method,
    handler: impl Handler<T, S>,
) -> MethodRouter<S> {
    let filter = MethodFilter::try_from(method.clone()).expect("the method is not supported");
    on(filter, handler)
}

/// Everything else that this router answers needs an accepted token, also if there is no such
/// endpoint.
pub(crate) fn protect<S: Clone + Send + Sync + 'static>(
    endpoints: Vec<Endpoint<S>>,
    login_endpoints: Vec<LoginEndpoint<S>>,
    authenticator: Arc<Authenticator>,
) -> Router<S> {
    let public = login_endpoints
        .into_iter()
        .fold(Router::new(), |router, endpoint| {
            router.route(endpoint.path, endpoint.handler)
        })
        .layer(DefaultBodyLimit::max(MAX_LOGIN_SIZE));
    check_permissions(endpoints)
        .fallback(async || StatusCode::NOT_FOUND)
        // Does not apply to what is added after it, so nothing else may follow.
        .layer(middleware::from_fn_with_state(authenticator, authenticate))
        .merge(public)
}

/// Does not authenticate requests, and rejects all that are not.
pub(crate) fn check_permissions<S: Clone + Send + Sync + 'static>(
    endpoints: Vec<Endpoint<S>>,
) -> Router<S> {
    endpoints
        .into_iter()
        .fold(Router::new(), |router, endpoint| {
            let check = middleware::from_fn_with_state(endpoint.permission, authorize);
            router.route(endpoint.path, endpoint.handler.route_layer(check))
        })
}

/// Adds the principal to the request.
async fn authenticate(
    State(authenticator): State<Arc<Authenticator>>,
    mut request: Request,
    next: Next,
) -> Response {
    let token = (request.headers().get(header::AUTHORIZATION))
        .and_then(|value| value.as_bytes().strip_prefix(b"Bearer "));
    let Some(token) = token else {
        return unauthorized();
    };
    let principal = match authenticator.authenticate(token).await {
        Ok(principal) => principal,
        Err(LoginError::Rejected) => return unauthorized(),
        Err(LoginError::Unavailable) => return StatusCode::SERVICE_UNAVAILABLE.into_response(),
    };
    request.extensions_mut().insert(principal);
    next.run(request).await
}

async fn authorize(State(permission): State<Permission>, request: Request, next: Next) -> Response {
    match request.extensions().get::<Principal>() {
        Some(principal) if principal.role.allows(permission) => next.run(request).await,
        Some(_) => StatusCode::FORBIDDEN.into_response(),
        // Only possible if the request was not authenticated by mistake.
        None => unauthorized(),
    }
}

pub(crate) fn unauthorized() -> Response {
    let scheme = HeaderValue::from_static("Bearer");
    let headers = [(header::WWW_AUTHENTICATE, scheme)];
    (StatusCode::UNAUTHORIZED, headers).into_response()
}
