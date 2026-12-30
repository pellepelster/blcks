//! Which domains can have a certificate.

/// Why there can not be a certificate for this domain, `None` if there can. Expects lower case letters.
pub(crate) fn problem_of_domain(domain: &str) -> Option<&'static str> {
    if domain.is_empty() {
        return Some("it is needed to use HTTPS");
    }
    if domain.len() > 253 {
        return Some("it is too long");
    }
    let labels: Vec<_> = domain.split('.').collect();
    // Unlike an id (NAMING-1), a label can also start with a digit.
    let is_known = |byte: u8| matches!(byte, b'a'..=b'z' | b'0'..=b'9' | b'-');
    let is_valid = |label: &&str| {
        label.bytes().all(is_known) && !label.starts_with('-') && !label.ends_with('-')
    };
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
        let [longest, too_long] = [63, 64].map(|length| format!("{}.org", "a".repeat(length)));
        for domain in [
            &longest,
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
            &too_long,
            &long,
        ] {
            assert!(problem_of_domain(domain).is_some(), "{domain}");
        }
    }
}
