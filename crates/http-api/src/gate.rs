//! Protects all endpoints of the API. A request first has to be authenticated, and then
//! needs the permission of the endpoint. Only the endpoints to log in are an exception.

use std::sync::Arc;

use aide::axum::routing::{ApiMethodRouter, delete_with, get_with, post_with, put_with};
use aide::operation::{OperationHandler, OperationInput, OperationOutput};
use aide::transform::TransformOperation;
use axum::Router;
use axum::extract::{DefaultBodyLimit, Request, State};
use axum::handler::Handler;
use axum::http::{HeaderMap, HeaderValue, Method, StatusCode, header};
use axum::middleware::{self, Next};
use axum::response::{IntoResponse, Response};
use axum::routing::MethodRouter;
use blcks_authentication::{Authenticator, LoginError, Permission, Principal};
use blcks_module::{Module, is_enabled};

use crate::ApiState;
use crate::endpoints::Endpoints;
use crate::openapi::protected;

/// Everybody can send answers to a login, so they are smaller than what is usually allowed.
const MAX_LOGIN_SIZE: usize = 16 * 1024;

/// Can not be created without the permission it needs.
#[derive(Clone)]
pub(crate) struct Endpoint<S> {
    /// Only the tests need it, the handler already contains it.
    #[cfg(test)]
    pub(crate) method: Method,
    pub(crate) path: String,
    pub(crate) permission: Permission,
    /// Rejects requests while this module is turned off (MODULE-8).
    pub(crate) only_while_on: Option<Arc<dyn Module>>,
    pub(crate) handler: ApiMethodRouter<S>,
}

impl<S: Clone + Send + Sync + 'static> Endpoint<S> {
    /// Panics if the method can not be used for endpoints.
    pub(crate) fn new<T: 'static, I: OperationInput, O: OperationOutput>(
        method: Method,
        path: &str,
        permission: Permission,
        handler: impl Handler<T, S> + OperationHandler<I, O>,
        describe: impl FnOnce(TransformOperation<'_>) -> TransformOperation<'_>,
    ) -> Self {
        Self {
            handler: handle(&method, handler, describe, true),
            #[cfg(test)]
            method,
            path: path.to_string(),
            permission,
            only_while_on: None,
        }
    }
}

/// Can be used without a token, so it must only be used to log in.
#[derive(Clone)]
pub(crate) struct LoginEndpoint<S> {
    /// Only the tests need it, the handler already contains it.
    #[cfg(test)]
    pub(crate) method: Method,
    pub(crate) path: String,
    pub(crate) handler: ApiMethodRouter<S>,
}

impl<S: Clone + Send + Sync + 'static> LoginEndpoint<S> {
    /// Panics if the method can not be used for endpoints.
    pub(crate) fn new<T: 'static, I: OperationInput, O: OperationOutput>(
        method: Method,
        path: &str,
        handler: impl Handler<T, S> + OperationHandler<I, O>,
        describe: impl FnOnce(TransformOperation<'_>) -> TransformOperation<'_>,
    ) -> Self {
        Self {
            handler: handle(&method, handler, describe, false),
            #[cfg(test)]
            method,
            path: path.to_string(),
        }
    }
}

fn handle<T: 'static, I: OperationInput, O: OperationOutput, S: Clone + Send + Sync + 'static>(
    method: &Method,
    handler: impl Handler<T, S> + OperationHandler<I, O>,
    describe: impl FnOnce(TransformOperation<'_>) -> TransformOperation<'_>,
    needs_token: bool,
) -> ApiMethodRouter<S> {
    // A function, because the compiler does not accept a closure that returns what it was given.
    fn with_token(
        describe: impl FnOnce(TransformOperation<'_>) -> TransformOperation<'_>,
        needs_token: bool,
    ) -> impl FnOnce(TransformOperation<'_>) -> TransformOperation<'_> {
        move |operation| {
            let operation = describe(operation);
            if needs_token {
                protected(operation)
            } else {
                operation
            }
        }
    }
    let describe = with_token(describe, needs_token);
    match *method {
        Method::GET => get_with(handler, describe),
        Method::PUT => put_with(handler, describe),
        Method::POST => post_with(handler, describe),
        Method::DELETE => delete_with(handler, describe),
        _ => panic!("the method is not supported"),
    }
}

/// Everything else that this router answers needs an accepted token, also if there is no such
/// endpoint.
pub(crate) fn protect(
    endpoints: Endpoints,
    authenticator: Arc<Authenticator>,
) -> Router<Arc<ApiState>> {
    let public = endpoints
        .public
        .into_iter()
        .fold(Router::new(), |router, endpoint| {
            router.route(&endpoint.path, endpoint.handler.into())
        })
        .layer(DefaultBodyLimit::max(MAX_LOGIN_SIZE));
    check_permissions(endpoints.protected)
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
            let mut handler = MethodRouter::from(endpoint.handler);
            // Before the next layer, so that only those with the permission get to know it.
            if let Some(module) = endpoint.only_while_on {
                handler = handler.route_layer(middleware::from_fn_with_state(module, check_on));
            }
            router.route(&endpoint.path, handler.route_layer(check))
        })
}

/// Adds the principal to the request.
async fn authenticate(
    State(authenticator): State<Arc<Authenticator>>,
    mut request: Request,
    next: Next,
) -> Response {
    let Some(token) = token_of(request.headers()) else {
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

async fn check_on(State(module): State<Arc<dyn Module>>, request: Request, next: Next) -> Response {
    match is_enabled(&*module).await {
        Ok(Some(false)) => {
            let reason = format!("{} is turned off", module.name());
            (StatusCode::CONFLICT, reason).into_response()
        }
        Ok(_) => next.run(request).await,
        Err(error) => crate::endpoints::unexpected(error).into_response(),
    }
}

pub(crate) fn token_of(headers: &HeaderMap) -> Option<&[u8]> {
    const SCHEME: &[u8] = b"Bearer ";
    let value = headers.get(header::AUTHORIZATION)?.as_bytes();
    let (scheme, token) = value.split_at_checked(SCHEME.len())?;
    // Upper and lower case are the same (RFC 9110).
    scheme.eq_ignore_ascii_case(SCHEME).then_some(token)
}

pub(crate) fn unauthorized() -> Response {
    let scheme = HeaderValue::from_static("Bearer");
    let headers = [(header::WWW_AUTHENTICATE, scheme)];
    (StatusCode::UNAUTHORIZED, headers).into_response()
}
