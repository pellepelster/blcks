//! Who sends a request, what they are allowed to do, and how they log in. Does not depend on how
//! requests are received.

mod address;
mod authenticator;
mod module;
mod principal;
mod token;
mod users;

pub use self::address::{account_id, parse_address};
pub use self::authenticator::{Authenticator, LoginFailure, LoginInfo};
pub use self::module::{
    AuthenticationModule, LOGIN, LoginAnswer, LoginError, LoginField, LoginProgress, LoginStep,
    STATE,
};
pub use self::principal::{Permission, Principal, Role};
pub use self::token::{Token, is_jwt};
pub use self::users::{KnownUser, UserDirectory};
