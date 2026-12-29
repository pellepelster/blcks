//! Which codes and sessions are valid. Knows nothing about emails and the time, so all of it can be
//! tested.

use std::collections::{HashMap, VecDeque};
use std::time::{Duration, Instant};

use blcks_encryption::{KEY, Key};
use sha2::{Digest, Sha256};
use subtle::ConstantTimeEq;
use zeroize::Zeroizing;

pub(crate) const SESSION_DURATION: Duration = Duration::from_secs(8 * 60 * 60);
const CODE_DURATION: Duration = Duration::from_secs(15 * 60);
/// With this, a code can not be found by trying.
const MAX_TRIES: u8 = 5;

/// The limits of the codes within the window. The second one is for all addresses together, so that the
/// mail server does not get too much to do.
const WINDOW: Duration = Duration::from_secs(60 * 60);
const MAX_CODES_PER_ADDRESS: usize = 5;
pub(crate) const MAX_CODES: usize = 60;

/// Without characters that look like others.
const ALPHABET: &[u8; 32] = b"0123456789ABCDEFGHJKMNPQRSTVWXYZ";
/// 40 random bits.
const CODE_LENGTH: usize = 8;

type Hash = [u8; 32];

struct Login {
    address: String,
    code: Zeroizing<String>,
    tries: u8,
    expires_at: Instant,
}

/// Who has logged in.
#[derive(Clone, Debug, PartialEq, Eq)]
pub(crate) struct Owner {
    pub(crate) address: String,
    /// `None` for an administrator, otherwise from `KnownUser`.
    pub(crate) sessions: Option<String>,
}

struct Session {
    owner: Owner,
    expires_at: Instant,
}

/// Logins and sessions are only known by the hash of their random value. So how long it takes to find one
/// tells nothing about the value.
#[derive(Default)]
pub(crate) struct Codes {
    logins: HashMap<Hash, Login>,
    sessions: HashMap<Hash, Session>,
    /// Who got a code within the window, the oldest one first.
    created: VecDeque<(Instant, String)>,
}

impl Codes {
    /// Returns the state of the login, and the code to send. There is none if the address is not known,
    /// or got too many.
    pub(crate) fn create(
        &mut self,
        address: &str,
        known: bool,
        now: Instant,
    ) -> (String, Option<String>) {
        self.forget_expired(now);
        let state = random();
        let code = create_code();
        let of_address = self.created.iter().filter(|(_, other)| other == address);
        let allowed = of_address.count() < MAX_CODES_PER_ADDRESS && self.created.len() < MAX_CODES;
        if !known || !allowed {
            return (state.to_string(), None);
        }
        self.created.push_back((now, address.to_string()));
        let login = Login {
            address: address.to_string(),
            code: normalize(&code),
            tries: 0,
            expires_at: now + CODE_DURATION,
        };
        self.logins.insert(hash(state.as_bytes()), login);
        (state.to_string(), Some(code))
    }

    /// Returns the address of the login if the code is right, which only works once.
    pub(crate) fn redeem(&mut self, state: &str, code: &str, now: Instant) -> Option<String> {
        self.forget_expired(now);
        let key = hash(state.as_bytes());
        let login = self.logins.get_mut(&key)?;
        login.tries += 1;
        let is_right: bool = normalize(code)
            .as_bytes()
            .ct_eq(login.code.as_bytes())
            .into();
        if !is_right {
            if login.tries >= MAX_TRIES {
                self.logins.remove(&key);
            }
            return None;
        }
        Some(self.logins.remove(&key)?.address)
    }

    /// Returns the token of a new session.
    pub(crate) fn start_session(&mut self, owner: Owner, now: Instant) -> Zeroizing<String> {
        let token = random();
        let session = Session {
            owner,
            expires_at: now + SESSION_DURATION,
        };
        self.sessions.insert(hash(token.as_bytes()), session);
        token
    }

    pub(crate) fn owner_of(&self, token: &[u8], now: Instant) -> Option<Owner> {
        let session = self.sessions.get(&hash(token))?;
        (now < session.expires_at).then(|| session.owner.clone())
    }

    pub(crate) fn end_session(&mut self, token: &[u8]) {
        self.sessions.remove(&hash(token));
    }

    fn forget_expired(&mut self, now: Instant) {
        self.logins.retain(|_, login| now < login.expires_at);
        self.sessions.retain(|_, session| now < session.expires_at);
        self.created
            .retain(|(created, _)| now.saturating_duration_since(*created) < WINDOW);
    }
}

fn hash(value: &[u8]) -> Hash {
    Sha256::digest(value).into()
}

/// 256 random bits.
fn random() -> Zeroizing<String> {
    let key = Key::generate();
    // Has its final size, because growing it would leave copies behind.
    let mut text = Zeroizing::new(String::with_capacity(2 * KEY));
    for byte in key.as_bytes() {
        for half in [byte >> 4, byte & 15] {
            text.push(char::from_digit(half.into(), 16).expect("it is less than 16"));
        }
    }
    text
}

/// With a dash in the middle, which makes it easier to read.
fn create_code() -> String {
    let key = Key::generate();
    let mut code = String::with_capacity(CODE_LENGTH + 1);
    for (index, byte) in key.as_bytes()[..CODE_LENGTH].iter().enumerate() {
        if index == CODE_LENGTH / 2 {
            code.push('-');
        }
        // All characters have the same probability, because 256 is a multiple of 32.
        code.push(ALPHABET[usize::from(byte % 32)].into());
    }
    code
}

/// Accepts lower case, a different or no separation, and characters that look like the right ones.
fn normalize(code: &str) -> Zeroizing<String> {
    let code = code.chars().filter(|c| !c.is_whitespace() && *c != '-');
    let code = code.map(|c| match c.to_ascii_uppercase() {
        'O' => '0',
        'I' | 'L' => '1',
        c => c,
    });
    Zeroizing::new(code.collect())
}

#[cfg(test)]
mod tests {
    use super::*;

    const ADMIN: &str = "admin@example.org";

    /// The token of a new session, if the code is right.
    fn exchange(
        codes: &mut Codes,
        state: &str,
        code: &str,
        now: Instant,
    ) -> Option<Zeroizing<String>> {
        let address = codes.redeem(state, code, now)?;
        assert_eq!(address, ADMIN);
        Some(codes.start_session(owner(), now))
    }

    fn owner() -> Owner {
        Owner {
            address: ADMIN.to_string(),
            sessions: Some("a".to_string()),
        }
    }

    fn create(codes: &mut Codes, now: Instant) -> (String, String) {
        let (state, code) = codes.create(ADMIN, true, now);
        (state, code.expect("it gets a code"))
    }

    #[test]
    fn a_code_can_only_be_used_once() {
        let (mut codes, now) = (Codes::default(), Instant::now());
        let (state, code) = create(&mut codes, now);
        let token = exchange(&mut codes, &state, &code, now).unwrap();
        assert_eq!(codes.owner_of(token.as_bytes(), now), Some(owner()));
        assert!(exchange(&mut codes, &state, &code, now).is_none());
        // It is still valid.
        assert!(codes.owner_of(token.as_bytes(), now).is_some());
    }

    #[test]
    fn a_code_only_fits_to_its_own_login() {
        let (mut codes, now) = (Codes::default(), Instant::now());
        let (first, first_code) = create(&mut codes, now);
        let (second, second_code) = create(&mut codes, now);
        assert!(first != second && first_code != second_code);
        assert!(exchange(&mut codes, &first, &second_code, now).is_none());
        assert!(exchange(&mut codes, "", &first_code, now).is_none());
        assert!(exchange(&mut codes, &second, &second_code, now).is_some());
        assert!(exchange(&mut codes, &first, &first_code, now).is_some());
    }

    #[test]
    fn codes_and_sessions_expire() {
        let (mut codes, now) = (Codes::default(), Instant::now());
        let (state, code) = create(&mut codes, now);
        let late = now + CODE_DURATION;
        assert!(exchange(&mut codes, &state, &code, late).is_none());

        let (state, code) = create(&mut codes, now);
        let just_in_time = late - Duration::from_secs(1);
        let token = exchange(&mut codes, &state, &code, just_in_time).unwrap();
        let end = just_in_time + SESSION_DURATION;
        let before_end = end - Duration::from_secs(1);
        assert!(codes.owner_of(token.as_bytes(), before_end).is_some());
        assert!(codes.owner_of(token.as_bytes(), end).is_none());
        codes.forget_expired(end);
        assert!(codes.sessions.is_empty() && codes.logins.is_empty());
    }

    #[test]
    fn a_code_can_not_be_found_by_trying() {
        let (mut codes, now) = (Codes::default(), Instant::now());
        for (wrong, accepted) in [(MAX_TRIES - 1, true), (MAX_TRIES, false)] {
            let (state, code) = create(&mut codes, now);
            for _ in 0..wrong {
                assert!(exchange(&mut codes, &state, "wrong", now).is_none());
            }
            assert_eq!(exchange(&mut codes, &state, &code, now).is_some(), accepted);
        }
    }

    #[test]
    fn unknown_addresses_get_no_code() {
        let mut codes = Codes::default();
        for address in ["", "admin@example.com", "x"] {
            let (state, code) = codes.create(address, false, Instant::now());
            // Looks like any other.
            assert_eq!((state.len(), code), (2 * KEY, None), "{address}");
        }
        assert!(codes.logins.is_empty() && codes.created.is_empty());
    }

    #[test]
    fn limits_the_codes() {
        let (mut codes, now) = (Codes::default(), Instant::now());
        for _ in 0..MAX_CODES_PER_ADDRESS {
            create(&mut codes, now);
        }
        assert_eq!(codes.create(ADMIN, true, now).1, None);
        // Others are not affected.
        assert!(codes.create("other@example.org", true, now).1.is_some());
        let later = now + WINDOW;
        create(&mut codes, later);

        let many = (0..=MAX_CODES).map(|index| format!("{index}@example.org"));
        let mut codes = Codes::default();
        let created = many.filter(|address| codes.create(address, true, now).1.is_some());
        assert_eq!(created.count(), MAX_CODES);
    }

    #[test]
    fn codes_are_easy_to_enter() {
        let code = create_code();
        assert_eq!((code.len(), code.find('-')), (CODE_LENGTH + 1, Some(4)));
        assert!(!code.contains(['I', 'L', 'O', 'U']));
        assert_eq!(*normalize(" 0oIl-abcd "), *"0011ABCD");
        assert_eq!(*normalize("0011 ABCD"), *"0011ABCD");
    }

    #[test]
    fn only_the_session_of_the_token_ends() {
        let (mut codes, now) = (Codes::default(), Instant::now());
        let (first, second) = (
            codes.start_session(owner(), now),
            codes.start_session(owner(), now),
        );
        codes.end_session(b"unknown");
        codes.end_session(first.as_bytes());
        assert_eq!(codes.owner_of(first.as_bytes(), now), None);
        assert_eq!(codes.owner_of(second.as_bytes(), now), Some(owner()));
    }
}
