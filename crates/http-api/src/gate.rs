//! Protects all endpoints of the API. A request first has to be authenticated, and then
//! needs the permission of the endpoint. Only the endpoints to log in are an exception.

use std::sync::Arc;

use aide::axum::routing::ApiMethodRouter;
use aide::operation::{OperationHandler, OperationInput, OperationOutput};
use aide::transform::TransformOperation;
use async_trait::async_trait;
use axum::Router;
use axum::extract::{DefaultBodyLimit, Request, State};
use axum::handler::Handler;
use axum::http::{HeaderMap, HeaderValue, Method, StatusCode, header};
use axum::middleware::{self, Next};
use axum::response::{IntoResponse, Response};
use axum::routing::MethodRouter;
use blcks_authentication::{Authenticator, LoginError};
use blcks_endpoint::{
    Endpoint, Failure, Permission, Principal, Session, SessionCheck, handler_of, texts as general,
};
use blcks_module::{Module, is_enabled};

use crate::ApiState;
use crate::endpoints::Endpoints;
use crate::texts;

/// Everybody can send answers to a login, so they are smaller than what is usually allowed.
const MAX_LOGIN_SIZE: usize = 16 * 1024;

/// An endpoint that needs a token.
#[derive(Clone)]
pub(crate) struct ProtectedEndpoint {
    pub(crate) endpoint: Endpoint<Arc<ApiState>>,
    /// Rejects requests while this module is turned off (MODULE-8).
    pub(crate) only_while_on: Option<Arc<dyn Module>>,
}

impl From<Endpoint<Arc<ApiState>>> for ProtectedEndpoint {
    fn from(endpoint: Endpoint<Arc<ApiState>>) -> Self {
        Self {
            endpoint,
            only_while_on: None,
        }
    }
}

/// Can be used without a token, so it must only be used to log in. Modules can not have one.
#[derive(Clone)]
pub(crate) struct LoginEndpoint {
    /// Only the tests need it, the handler already contains it.
    #[cfg(test)]
    pub(crate) method: Method,
    pub(crate) path: String,
    pub(crate) handler: ApiMethodRouter<Arc<ApiState>>,
}

impl LoginEndpoint {
    /// Panics if the method can not be used for endpoints.
    pub(crate) fn new<T: 'static, I: OperationInput, O: OperationOutput>(
        method: Method,
        path: &str,
        handler: impl Handler<T, Arc<ApiState>> + OperationHandler<I, O>,
        describe: impl FnOnce(TransformOperation<'_>) -> TransformOperation<'_>,
    ) -> Self {
        Self {
            handler: handler_of(&method, handler, describe),
            #[cfg(test)]
            method,
            path: path.to_string(),
        }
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
pub(crate) fn check_permissions(endpoints: Vec<ProtectedEndpoint>) -> Router<Arc<ApiState>> {
    endpoints
        .into_iter()
        .fold(Router::new(), |router, protected| {
            let ProtectedEndpoint {
                endpoint,
                only_while_on,
            } = protected;
            let check = middleware::from_fn_with_state(endpoint.permission, authorize);
            let mut handler = MethodRouter::from(endpoint.handler);
            // Before the next layer, so that only those with the permission get to know it.
            if let Some(module) = only_while_on {
                handler = handler.route_layer(middleware::from_fn_with_state(module, check_on));
            }
            router.route(&endpoint.path, handler.route_layer(check))
        })
}

/// The token of one request.
struct TokenCheck {
    authenticator: Arc<Authenticator>,
    /// The header with the token.
    header: HeaderValue,
}

#[async_trait]
impl SessionCheck for TokenCheck {
    async fn principal(&self) -> Option<Principal> {
        let token = token_in(&self.header)?;
        self.authenticator.authenticate(token).await.ok()
    }
}

/// Adds the principal and the session to the request.
async fn authenticate(
    State(authenticator): State<Arc<Authenticator>>,
    mut request: Request,
    next: Next,
) -> Response {
    let header = request.headers().get(header::AUTHORIZATION).cloned();
    let Some(header) = header else {
        return unauthorized();
    };
    let Some(token) = token_in(&header) else {
        return unauthorized();
    };
    let principal = match authenticator.authenticate(token).await {
        Ok(principal) => principal,
        Err(LoginError::Rejected) => return unauthorized(),
        Err(LoginError::Unavailable) => return Failure::unavailable().into_response(),
    };
    let session = Session::new(TokenCheck {
        authenticator,
        header,
    });
    let extensions = request.extensions_mut();
    extensions.insert(principal);
    extensions.insert(session);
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
        Ok(Some(false)) => Failure::new(StatusCode::CONFLICT, &texts::MODULE_OFF).into_response(),
        Ok(_) => next.run(request).await,
        Err(error) => Failure::unexpected(error).into_response(),
    }
}

pub(crate) fn token_of(headers: &HeaderMap) -> Option<&[u8]> {
    token_in(headers.get(header::AUTHORIZATION)?)
}

fn token_in(header: &HeaderValue) -> Option<&[u8]> {
    const SCHEME: &[u8] = b"Bearer ";
    let value = header.as_bytes();
    let (scheme, token) = value.split_at_checked(SCHEME.len())?;
    // Upper and lower case are the same (RFC 9110).
    scheme.eq_ignore_ascii_case(SCHEME).then_some(token)
}

fn unauthorized() -> Response {
    Failure::new(StatusCode::UNAUTHORIZED, &general::UNAUTHORIZED).into_response()
}
