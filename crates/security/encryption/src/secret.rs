use std::collections::HashMap;
use std::fmt;

use zeroize::Zeroizing;

/// Minimum estimated entropy, in bits, a secret must have to be accepted.
pub(crate) const MIN_ENTROPY_BITS: f64 = 128.0;

/// A secret that passed the entropy check. It is erased when dropped, and its value is never part of the
/// `Debug` output.
pub struct Secret(Zeroizing<String>);

#[derive(Debug, PartialEq)]
pub struct WeakSecret {
    entropy_bits: f64,
}

impl Secret {
    pub fn new(value: impl Into<Zeroizing<String>>) -> Result<Self, WeakSecret> {
        let value = value.into();
        let entropy_bits = estimate_entropy_bits(&value);
        if entropy_bits < MIN_ENTROPY_BITS {
            return Err(WeakSecret { entropy_bits });
        }
        Ok(Self(value))
    }

    pub fn as_bytes(&self) -> &[u8] {
        self.0.as_bytes()
    }
}

impl fmt::Debug for Secret {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "Secret([redacted], {} bytes)", self.0.len())
    }
}

impl fmt::Display for WeakSecret {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(
            f,
            "too weak: estimated entropy is {:.1} bits, at least {MIN_ENTROPY_BITS} bits are \
             required (generate one with e.g. `openssl rand -hex 32`)",
            self.entropy_bits
        )
    }
}

impl std::error::Error for WeakSecret {}

/// Shannon entropy of the character distribution, multiplied by the length.
///
/// This only looks at character frequencies, so it catches short and repetitive secrets, but
/// not predictable ones such as long dictionary phrases or keyboard sequences.
fn estimate_entropy_bits(value: &str) -> f64 {
    let mut counts: HashMap<char, usize> = HashMap::new();
    for c in value.chars() {
        *counts.entry(c).or_default() += 1;
    }

    let length = value.chars().count() as f64;
    counts
        .values()
        .map(|&count| count as f64 * (length / count as f64).log2())
        .sum()
}

#[cfg(test)]
mod tests {
    use super::*;

    const STRONG: &str = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08";

    #[test]
    fn estimates_entropy() {
        assert_eq!(estimate_entropy_bits(""), 0.0);
        assert_eq!(estimate_entropy_bits("aaaaaaaa"), 0.0);
        assert_eq!(estimate_entropy_bits("abababab"), 8.0);
        assert_eq!(estimate_entropy_bits("0123456789abcdef"), 64.0);
    }

    #[test]
    fn accepts_exactly_the_minimum() {
        assert!(Secret::new("0123456789abcdef".repeat(2)).is_ok());
    }

    #[test]
    fn rejects_weak_secrets() {
        for weak in ["", "password", "correct horse battery", &"a".repeat(1000)] {
            assert!(Secret::new(weak.to_string()).is_err(), "accepted {weak:?}");
        }
    }

    #[test]
    fn debug_does_not_reveal_the_secret() {
        let secret = Secret::new(STRONG.to_string()).unwrap();
        assert!(!format!("{secret:?}").contains(STRONG));
    }
}
