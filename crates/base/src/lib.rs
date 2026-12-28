//! What all other crates can use. It uses none of them.

/// Panics if the name is not a valid domain label, as all IDs are (NAMING-1), so it does not compile if it
/// is used for a constant.
pub const fn check_id(name: &str) {
    if let Some(problem) = problem_of_id(name) {
        panic!("{}", problem);
    }
}

/// Why the name is not valid (NAMING-1), `None` if it is.
pub const fn problem_of_id(name: &str) -> Option<&'static str> {
    let bytes = name.as_bytes();
    if bytes.is_empty() || !bytes[0].is_ascii_lowercase() {
        return Some("the name needs to start with a letter from a to z");
    }
    if bytes.len() > 63 {
        return Some("the name can have at most 63 characters");
    }
    if bytes[bytes.len() - 1] == b'-' {
        return Some("the name can not end with -");
    }
    let mut index = 0;
    while index < bytes.len() {
        if !matches!(bytes[index], b'a'..=b'z' | b'0'..=b'9' | b'-') {
            return Some("the name can only have the characters a-z, 0-9 and -");
        }
        index += 1;
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn naming_1_allows_only_valid_names() {
        let long = "a".repeat(63);
        for name in ["a", "node-data", "s3", "a--b", &long] {
            assert_eq!(problem_of_id(name), None, "{name}");
            check_id(name);
        }
        let too_long = long + "a";
        for (name, expected) in [
            ("", "start with a letter"),
            ("3s", "start with a letter"),
            ("-a", "start with a letter"),
            ("Key", "start with a letter"),
            ("a-", "end with -"),
            (&too_long, "at most 63"),
            ("aB", "only have the characters"),
            ("a_b", "only have the characters"),
            ("a/b", "only have the characters"),
            ("a.b", "only have the characters"),
            ("aä", "only have the characters"),
        ] {
            let problem = problem_of_id(name).unwrap();
            assert!(problem.contains(expected), "{name}: {problem}");
            assert!(std::panic::catch_unwind(|| check_id(name)).is_err());
        }
    }
}
