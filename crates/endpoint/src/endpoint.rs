//! An endpoint with the permission it needs. Whoever serves it has to check this.

use aide::axum::routing::{ApiMethodRouter, delete_with, get_with, post_with, put_with};
use aide::operation::{OperationHandler, OperationInput, OperationOutput};
use aide::transform::TransformOperation;
use axum::handler::Handler;
use axum::http::Method;

use crate::openapi::protected;
use crate::principal::Permission;

/// Can not be created without the permission it needs. The endpoints of a module have no state, because their
/// handlers know the module.
#[derive(Clone)]
pub struct Endpoint<S = ()> {
    pub method: Method,
    /// Below the path of the module (MODULE-5).
    pub path: String,
    pub permission: Permission,
    pub handler: ApiMethodRouter<S>,
}

impl<S: Clone + Send + Sync + 'static> Endpoint<S> {
    /// Panics if the method can not be used for endpoints.
    pub fn new<T: 'static, I: OperationInput, O: OperationOutput>(
        method: Method,
        path: &str,
        permission: Permission,
        handler: impl Handler<T, S> + OperationHandler<I, O>,
        describe: impl FnOnce(TransformOperation<'_>) -> TransformOperation<'_>,
    ) -> Self {
        // A function, because the compiler does not accept a closure that returns what it was given.
        fn with_token(
            describe: impl FnOnce(TransformOperation<'_>) -> TransformOperation<'_>,
        ) -> impl FnOnce(TransformOperation<'_>) -> TransformOperation<'_> {
            move |operation| protected(describe(operation))
        }
        Self {
            handler: handler_of(&method, handler, with_token(describe)),
            method,
            path: path.to_string(),
            permission,
        }
    }
}

impl Endpoint {
    /// For a router that has a state.
    pub fn with_any_state<S>(self) -> Endpoint<S> {
        Endpoint {
            method: self.method,
            path: self.path,
            permission: self.permission,
            handler: self.handler.with_state(()),
        }
    }
}

/// Does not describe that a token is needed. Panics if the method can not be used for endpoints.
pub fn handler_of<
    T: 'static,
    I: OperationInput,
    O: OperationOutput,
    S: Clone + Send + Sync + 'static,
>(
    method: &Method,
    handler: impl Handler<T, S> + OperationHandler<I, O>,
    describe: impl FnOnce(TransformOperation<'_>) -> TransformOperation<'_>,
) -> ApiMethodRouter<S> {
    match *method {
        Method::GET => get_with(handler, describe),
        Method::PUT => put_with(handler, describe),
        Method::POST => post_with(handler, describe),
        Method::DELETE => delete_with(handler, describe),
        _ => panic!("the method is not supported"),
    }
}
