//! Which codes are valid. Knows nothing about emails and the time, so all of it can be
//! tested.

use std::collections::{HashMap, VecDeque};
use std::net::IpAddr;
use std::time::{Duration, Instant};

use blcks_base::push_hex;
use blcks_encryption::{KEY, Key};
use sha2::{Digest, Sha256};
use subtle::ConstantTimeEq;
use zeroize::Zeroizing;

const CODE_DURATION: Duration = Duration::from_secs(15 * 60);
/// With this, a code can not be found by trying.
const MAX_TRIES: u8 = 5;

/// The limits of the codes within the window. The last one is for all addresses together, so that the
/// mail server does not get too much to do.
const WINDOW: Duration = Duration::from_secs(60 * 60);
const MAX_CODES_PER_ADDRESS: usize = 5;
pub(crate) const MAX_CODES: usize = 60;
/// The same for a single client. They are lower, so that one alone can not use up the codes of others.
const MAX_CODES_PER_ADDRESS_AND_CLIENT: usize = 3;
const MAX_CODES_PER_CLIENT: usize = 30;

/// Without characters that look like others.
const ALPHABET: &[u8; 32] = b"0123456789ABCDEFGHJKMNPQRSTVWXYZ";
/// 40 random bits.
const CODE_LENGTH: usize = 8;

type Hash = [u8; 32];

struct Created {
    at: Instant,
    client: IpAddr,
    address: String,
}

struct Login {
    address: String,
    code: Zeroizing<String>,
    tries: u8,
    expires_at: Instant,
}

/// Logins are only known by the hash of their random value. So how long it takes to find one
/// tells nothing about the value.
#[derive(Default)]
pub(crate) struct Codes {
    logins: HashMap<Hash, Login>,
    /// Who got a code within the window, the oldest one first.
    created: VecDeque<Created>,
}

impl Codes {
    /// Returns the state of the login, and the code to send. There is none if the address is not known,
    /// or got too many.
    pub(crate) fn create(
        &mut self,
        client: IpAddr,
        address: &str,
        known: bool,
        now: Instant,
    ) -> (String, Option<String>) {
        self.forget_expired(now);
        let state = random();
        let code = create_code();
        if !known || !self.is_allowed(client, address) {
            return (state.to_string(), None);
        }
        self.created.push_back(Created {
            at: now,
            client,
            address: address.to_string(),
        });
        let login = Login {
            address: address.to_string(),
            code: normalize(&code),
            tries: 0,
            expires_at: now + CODE_DURATION,
        };
        self.logins.insert(hash(state.as_bytes()), login);
        (state.to_string(), Some(code))
    }

    fn is_allowed(&self, client: IpAddr, address: &str) -> bool {
        let count = |is_counted: &dyn Fn(&Created) -> bool| {
            let created = self.created.iter();
            created.filter(|created| is_counted(created)).count()
        };
        self.created.len() < MAX_CODES
            && count(&|created| created.address == address) < MAX_CODES_PER_ADDRESS
            && count(&|created| created.client == client) < MAX_CODES_PER_CLIENT
            && count(&|created| created.client == client && created.address == address)
                < MAX_CODES_PER_ADDRESS_AND_CLIENT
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

    fn forget_expired(&mut self, now: Instant) {
        self.logins.retain(|_, login| now < login.expires_at);
        self.created
            .retain(|created| now.saturating_duration_since(created.at) < WINDOW);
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
    push_hex(&mut text, key.as_bytes());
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
    use std::net::Ipv4Addr;

    use super::*;

    const ADMIN: &str = "admin@example.org";
    const CLIENT: IpAddr = IpAddr::V4(Ipv4Addr::LOCALHOST);

    fn client(number: usize) -> IpAddr {
        Ipv4Addr::from_bits(number as u32).into()
    }

    fn exchange(codes: &mut Codes, state: &str, code: &str, now: Instant) -> Option<String> {
        codes.redeem(state, code, now)
    }

    fn create(codes: &mut Codes, now: Instant) -> (String, String) {
        let (state, code) = codes.create(CLIENT, ADMIN, true, now);
        (state, code.expect("it gets a code"))
    }

    #[test]
    fn a_code_can_only_be_used_once() {
        let (mut codes, now) = (Codes::default(), Instant::now());
        let (state, code) = create(&mut codes, now);
        let address = exchange(&mut codes, &state, &code, now);
        assert_eq!(address.as_deref(), Some(ADMIN));
        assert!(exchange(&mut codes, &state, &code, now).is_none());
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
    fn codes_expire() {
        let (mut codes, now) = (Codes::default(), Instant::now());
        let (state, code) = create(&mut codes, now);
        let late = now + CODE_DURATION;
        assert!(exchange(&mut codes, &state, &code, late).is_none());

        let (state, code) = create(&mut codes, now);
        let just_in_time = late - Duration::from_secs(1);
        assert!(exchange(&mut codes, &state, &code, just_in_time).is_some());
        create(&mut codes, now);
        codes.forget_expired(late);
        assert!(codes.logins.is_empty());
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
            let (state, code) = codes.create(CLIENT, address, false, Instant::now());
            // Looks like any other.
            assert_eq!((state.len(), code), (2 * KEY, None), "{address}");
        }
        assert!(codes.logins.is_empty() && codes.created.is_empty());
    }

    #[test]
    fn limits_the_codes() {
        let (mut codes, now) = (Codes::default(), Instant::now());
        for index in 0..MAX_CODES_PER_ADDRESS {
            let (_, code) = codes.create(client(index), ADMIN, true, now);
            assert!(code.is_some());
        }
        assert_eq!(codes.create(CLIENT, ADMIN, true, now).1, None);
        // Others are not affected.
        let other = codes.create(CLIENT, "other@example.org", true, now);
        assert!(other.1.is_some());
        let later = now + WINDOW;
        create(&mut codes, later);

        let mut codes = Codes::default();
        let created = (0..=MAX_CODES).filter(|index| {
            let address = format!("{index}@example.org");
            codes
                .create(client(*index), &address, true, now)
                .1
                .is_some()
        });
        assert_eq!(created.count(), MAX_CODES);
    }

    #[test]
    fn a_client_can_not_use_up_the_codes_of_others() {
        let (mut codes, now) = (Codes::default(), Instant::now());
        let mut ask = |client, address: &str| codes.create(client, address, true, now).1.is_some();
        let (stranger, owner) = (client(1), client(2));
        let asked = (0..10).filter(|_| ask(stranger, ADMIN));
        assert_eq!(asked.count(), MAX_CODES_PER_ADDRESS_AND_CLIENT);
        assert!(ask(owner, ADMIN));

        let asked = (0..MAX_CODES).filter(|index| ask(stranger, &format!("{index}@example.org")));
        assert_eq!(
            asked.count(),
            MAX_CODES_PER_CLIENT - MAX_CODES_PER_ADDRESS_AND_CLIENT
        );
        assert!(ask(owner, "other@example.org"));
    }

    #[test]
    fn codes_are_easy_to_enter() {
        let code = create_code();
        assert_eq!((code.len(), code.find('-')), (CODE_LENGTH + 1, Some(4)));
        assert!(!code.contains(['I', 'L', 'O', 'U']));
        assert_eq!(*normalize(" 0oIl-abcd "), *"0011ABCD");
        assert_eq!(*normalize("0011 ABCD"), *"0011ABCD");
    }
}
