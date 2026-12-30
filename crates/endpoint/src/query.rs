//! Reads what a request has after the question mark.

use aide::OperationInput;
use axum::extract::{FromRequestParts, Query};
use axum::http::StatusCode;
use axum::http::request::Parts;
use blcks_base::{MAX_LIMIT, Page, PageRequest};
use blcks_problem::Problem;
use serde::de::DeserializeOwned;

use crate::failure::Failure;
use crate::model::{PageQueryRequest, PageResponse};
use crate::texts;

/// Which part of a list is requested.
pub struct Paged(pub PageRequest);

impl<S: Send + Sync> FromRequestParts<S> for Paged {
    type Rejection = Failure;

    async fn from_request_parts(parts: &mut Parts, state: &S) -> Result<Self, Failure> {
        let QueryOf(raw) = QueryOf::<PageQueryRequest>::from_request_parts(parts, state).await?;
        let mut page = PageRequest::default();
        let mut errors = Vec::new();
        match raw.offset.map(|offset| offset.parse()) {
            None => {}
            Some(Ok(offset)) if offset >= 0 => page.offset = offset,
            Some(_) => errors.push(Problem::from(&texts::INVALID_OFFSET)),
        }
        match raw.limit.map(|limit| limit.parse()) {
            None => {}
            Some(Ok(limit)) if (1..=MAX_LIMIT).contains(&limit) => page.limit = limit,
            Some(_) => errors.push(Problem::from(&texts::INVALID_LIMIT).with(MAX_LIMIT)),
        }
        if errors.is_empty() {
            return Ok(Self(page));
        }
        Err(Failure::of_values(errors))
    }
}

impl OperationInput for Paged {}

/// The part of the path after the question mark.
pub struct QueryOf<T>(pub T);

impl<S: Send + Sync, T: DeserializeOwned> FromRequestParts<S> for QueryOf<T> {
    type Rejection = Failure;

    async fn from_request_parts(parts: &mut Parts, _: &S) -> Result<Self, Failure> {
        let query = Query::try_from_uri(&parts.uri);
        query
            .map(|Query(query)| Self(query))
            .map_err(|_| Failure::new(StatusCode::BAD_REQUEST, &texts::MALFORMED_REQUEST))
    }
}

impl<T> OperationInput for QueryOf<T> {}

/// The answer with a part of a list, as the API has it.
pub fn page_of<T, R: From<T>>(page: Page<T>) -> PageResponse<R> {
    page.into()
}
