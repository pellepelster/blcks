//! Which domains can have a certificate.

use blcks_base::problem_of_id;

/// Why there can not be a certificate for this domain, `None` if there can. Expects lower case letters.
pub(crate) fn problem_of_domain(domain: &str) -> Option<&'static str> {
    if domain.is_empty() {
        return Some("it is needed to use HTTPS");
    }
    if domain.len() > 253 {
        return Some("it is too long");
    }
    let labels: Vec<_> = domain.split('.').collect();
    // Labels can also start with a digit.
    let is_valid =
        |label: &&str| problem_of_id(&format!("a{label}")).is_none() && !label.starts_with('-');
    if labels.len() < 2
        || !labels
            .iter()
            .all(|label| !label.is_empty() && label.len() <= 63)
    {
        return Some("it has to be a full name, e.g. blcks.example.org");
    }
    let is_address = labels
        .iter()
        .all(|label| label.bytes().all(|byte| byte.is_ascii_digit()));
    if is_address || !labels.iter().all(is_valid) {
        return Some("it has to be a full name without other characters, e.g. blcks.example.org");
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_full_names_can_have_a_certificate() {
        for domain in [
            "blcks.example.org",
            "example.org",
            "xn--bcher-kva.example",
            "1a.3com.com",
        ] {
            assert_eq!(problem_of_domain(domain), None, "{domain}");
        }
        let long = format!("{}.org", "a.".repeat(130));
        for domain in [
            "",
            "localhost",
            "192.0.2.1",
            "*.example.org",
            "example.org.",
            ".example.org",
            "a..org",
            "-a.org",
            "a-.org",
            "https://example.org",
            "example.org:443",
            "example.org/a",
            "EXAMPLE.org",
            "a b.org",
            "bücher.example",
            &long,
        ] {
            assert!(problem_of_domain(domain).is_some(), "{domain}");
        }
    }
}
