//! What all other crates can use. It uses none of them.

mod connections;
mod constants;
mod page;

use std::net::{IpAddr, Ipv6Addr};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

pub use self::connections::{ConnectionLimit, ConnectionSlot, CountedConnection};
pub use self::constants::{DEFAULT_LIMIT, MAX_LIMIT};
pub use self::page::{Page, PageRequest, Pagination};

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

/// What counts as one client when something is limited. A single computer usually has a whole IPv6 network of 64
/// bits, so all of its addresses are the same one.
pub fn client_of(address: IpAddr) -> IpAddr {
    match address.to_canonical() {
        IpAddr::V6(address) => Ipv6Addr::from_bits(address.to_bits() >> 64 << 64).into(),
        address => address,
    }
}

/// How long ago 1970 began, zero if the clock of this computer is wrong and older than that.
pub fn time_since_1970() -> Duration {
    let time = SystemTime::now().duration_since(UNIX_EPOCH);
    time.unwrap_or_default()
}

/// The same in seconds.
pub fn seconds_since_1970() -> u64 {
    time_since_1970().as_secs()
}

/// In lower case.
pub fn hex(bytes: &[u8]) -> String {
    let mut text = String::with_capacity(2 * bytes.len());
    push_hex(&mut text, bytes);
    text
}

/// Leaves no copy of a secret behind if the text already has room for two characters per byte.
pub fn push_hex(text: &mut String, bytes: &[u8]) {
    for byte in bytes {
        for half in [byte >> 4, byte & 15] {
            text.push(char::from_digit(half.into(), 16).expect("it is less than 16"));
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn all_addresses_of_a_computer_are_one_client() {
        for (address, expected) in [
            ("192.0.2.1", "192.0.2.1"),
            ("::ffff:192.0.2.1", "192.0.2.1"),
            ("2001:db8:1:2:3:4:5:6", "2001:db8:1:2::"),
            ("2001:db8:1:2::9", "2001:db8:1:2::"),
        ] {
            let client = client_of(address.parse().unwrap());
            assert_eq!(client, expected.parse::<IpAddr>().unwrap(), "{address}");
        }
    }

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

    #[test]
    fn hex_has_two_characters_for_each_byte() {
        assert_eq!(hex(&[]), "");
        assert_eq!(hex(&[0, 9, 10, 0x7f, 0xff]), "00090a7fff");
        let mut text = String::with_capacity(8);
        let before = text.as_ptr();
        push_hex(&mut text, &[1, 2, 3, 4]);
        assert_eq!((text.as_str(), text.as_ptr()), ("01020304", before));
    }
}
