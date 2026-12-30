//! What a module needs to define its own endpoints (API-11). Serves nothing itself.

mod constants;
mod endpoint;
mod failure;
mod model;
pub mod openapi;
mod principal;
mod query;
mod session;
pub mod texts;

pub use self::constants::PAGE_QUERY;
pub use self::endpoint::{Endpoint, handler_of};
pub use self::failure::{ApiErrorMessage, ApiErrorResponse, Failure, describe_errors, language_of};
pub use self::model::{PageResponse, PaginationResponse, TimeResponse};
pub use self::principal::{Permission, Principal, Role};
pub use self::query::{Paged, QueryOf, page_of};
pub use self::session::{Session, SessionCheck};
