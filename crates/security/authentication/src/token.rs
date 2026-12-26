//! What a login returns, to be sent with each request.

use std::time::Duration;

use zeroize::Zeroizing;

/// Only the login module that created it knows what it means. Erased when it is dropped.
#[derive(PartialEq, Eq)]
pub struct Token {
    pub value: Zeroizing<String>,
    /// `None` if it does not expire by itself.
    pub expires_in: Option<Duration>,
}

/// Whether it has the form of a JWT, not whether it is valid.
pub fn is_jwt(token: &[u8]) -> bool {
    // The header is a JSON object, whose first characters are always the same.
    token.starts_with(b"eyJ") && token.iter().filter(|byte| **byte == b'.').count() == 2
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn recognizes_the_form_of_a_jwt() {
        assert!(is_jwt(b"eyJhbGciOiJIUzI1NiJ9.e30.c2lnbmF0dXJl"));
        assert!(is_jwt(b"eyJhbGciOiJub25lIn0.e30."));
        for other in ["", "0123456789abcdef", "eyJ", "eyJ.a", "a.b.c", "eyJ.a.b.c"] {
            assert!(!is_jwt(other.as_bytes()), "{other}");
        }
    }
}
