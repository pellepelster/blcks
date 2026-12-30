//! Who sends a request, what they are allowed to do, and how they log in. Does not depend on how
//! requests are received.

mod address;
mod authenticator;
mod constants;
mod module;
mod token;
mod users;

pub use blcks_endpoint::{Permission, Principal, Role};

pub use self::address::{account_id, parse_address};
pub use self::authenticator::{Authenticator, LoginFailure, LoginInfo};
pub use self::constants::{LOGIN, STATE};
pub use self::module::{
    AuthenticationModule, LoginAnswer, LoginError, LoginField, LoginProgress, LoginStep,
};
pub use self::token::{Token, is_jwt};
pub use self::users::{KnownUser, UserDirectory};
