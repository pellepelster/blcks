//! Long lists are read in parts.

use crate::constants::DEFAULT_LIMIT;

/// Which part of a list is requested.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct PageRequest {
    pub offset: i64,
    pub limit: u32,
}

impl Default for PageRequest {
    fn default() -> Self {
        Self {
            offset: 0,
            limit: DEFAULT_LIMIT,
        }
    }
}

impl PageRequest {
    /// The answer, with the entries of this part and the number of all.
    pub fn of<T>(self, items: Vec<T>, total: i64) -> Page<T> {
        let Self { offset, limit } = self;
        let pagination = Pagination {
            offset,
            limit,
            total,
        };
        Page { items, pagination }
    }
}

/// A part of a list.
#[derive(Clone, Debug, PartialEq)]
pub struct Page<T> {
    pub items: Vec<T>,
    pub pagination: Pagination,
}

/// Which part of a list a page is.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Pagination {
    pub offset: i64,
    pub limit: u32,
    /// Of all pages together.
    pub total: i64,
}
