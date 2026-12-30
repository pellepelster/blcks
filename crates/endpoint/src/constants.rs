//! All constants of this crate (CODE-1).

/// The name of the security scheme.
pub const TOKEN: &str = "token";

/// What a request for a part of a list has after the question mark: the names, types and descriptions.
pub const PAGE_QUERY: [(&str, &str, &str); 2] = [
    (
        "offset",
        "integer",
        "Where the page starts in the whole list, 0 by default.",
    ),
    (
        "limit",
        "integer",
        "How many entries the page has at most, 50 by default and 100 at most.",
    ),
];
