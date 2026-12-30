//! The API types that the endpoints of different modules have (API-13, CODE-2).

use blcks_base::{Page, Pagination};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize, Serializer, ser};
use time::OffsetDateTime;
use time::macros::format_description;

/// Milliseconds since 1970, sent as text, e.g. `2026-10-29T08:00:00.000Z`.
#[derive(JsonSchema)]
#[schemars(inline, transparent)]
pub struct TimeResponse(#[schemars(with = "String")] i64);

impl TimeResponse {
    pub fn from_milliseconds(milliseconds: i64) -> Self {
        Self(milliseconds)
    }
}

impl Serialize for TimeResponse {
    fn serialize<S: Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
        // Always has the same length, so that all clients understand it.
        let format = format_description!(
            "[year]-[month]-[day]T[hour]:[minute]:[second].[subsecond digits:3]Z"
        );
        let nanoseconds = i128::from(self.0) * 1_000_000;
        let time = OffsetDateTime::from_unix_timestamp_nanos(nanoseconds);
        let time = time.map_err(ser::Error::custom)?.format(format);
        serializer.serialize_str(&time.map_err(ser::Error::custom)?)
    }
}

/// Which part of a list is requested, as it is in the path.
#[derive(Deserialize)]
pub(crate) struct PageQueryRequest {
    pub(crate) offset: Option<String>,
    pub(crate) limit: Option<String>,
}

#[derive(Serialize, JsonSchema)]
#[schemars(rename = "PageOf{T}")]
pub struct PageResponse<T> {
    items: Vec<T>,
    pagination: PaginationResponse,
}

impl<T, R: From<T>> From<Page<T>> for PageResponse<R> {
    fn from(page: Page<T>) -> Self {
        Self {
            items: page.items.into_iter().map(R::from).collect(),
            pagination: page.pagination.into(),
        }
    }
}

#[derive(Serialize, JsonSchema)]
pub struct PaginationResponse {
    offset: i64,
    limit: u32,
    /// Of all pages together.
    total: i64,
}

impl From<Pagination> for PaginationResponse {
    fn from(pagination: Pagination) -> Self {
        Self {
            offset: pagination.offset,
            limit: pagination.limit,
            total: pagination.total,
        }
    }
}

#[cfg(test)]
mod tests {
    use serde_json::json;

    use super::*;

    #[test]
    fn times_always_have_the_same_length() {
        for (milliseconds, expected) in [
            (0, "1970-01-01T00:00:00.000Z"),
            (1_793_260_800_007, "2026-10-29T08:00:00.007Z"),
            (1_793_260_800_120, "2026-10-29T08:00:00.120Z"),
        ] {
            assert_eq!(
                json!(TimeResponse::from_milliseconds(milliseconds)),
                expected
            );
        }
    }
}
