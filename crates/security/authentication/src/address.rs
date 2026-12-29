//! Email addresses of those who can log in.

use lettre::Address;

/// In the only form in which addresses are compared: without spaces around it, and in lower case. `None` if
/// it is not valid.
pub fn parse_address(address: &str) -> Option<String> {
    let address: Address = address.trim().to_lowercase().parse().ok()?;
    Some(address.to_string())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn addresses_have_only_one_form() {
        for address in ["a@example.org", " A@Example.ORG\n"] {
            assert_eq!(parse_address(address).unwrap(), "a@example.org");
        }
        for address in [
            "",
            "a",
            "a@",
            "@example.org",
            "a b@example.org",
            "A <a@example.org>",
        ] {
            assert_eq!(parse_address(address), None, "{address}");
        }
    }
}
