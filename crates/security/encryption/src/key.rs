//! Keys in memory.

use std::alloc::{Layout, alloc_zeroed, dealloc, handle_alloc_error};
use std::fmt;
use std::ptr::NonNull;
use std::sync::Once;

use chacha20poly1305::aead::Generate;
use rustix::mm::{mlock, munlock};
use rustix::param::page_size;
use subtle::ConstantTimeEq;
use zeroize::{Zeroize, Zeroizing};

pub const KEY: usize = 32;

/// Erased when it is dropped, and never written to swap. There is only one copy of it, use an `Arc`
/// to share it.
///
/// Uses a whole memory page, because pages can only be locked as a whole, and unlocking one must not
/// affect other keys. Their size depends on the system.
pub struct Key(NonNull<[u8; KEY]>);

// SAFETY: the memory belongs only to the key, and is only changed with exclusive access to it.
unsafe impl Send for Key {}
// SAFETY: see above.
unsafe impl Sync for Key {}

fn page() -> Layout {
    Layout::from_size_align(page_size(), page_size()).expect("the size of a page is a power of two")
}

impl Key {
    /// The function gets a key of zeros, and has to fill it.
    pub fn new(fill: impl FnOnce(&mut [u8; KEY])) -> Self {
        // SAFETY: a page is never empty.
        let memory = unsafe { alloc_zeroed(page()) };
        let Some(memory) = NonNull::new(memory) else {
            handle_alloc_error(page());
        };
        let mut key = Self(memory.cast());
        // SAFETY: the page belongs to the key.
        let locked = unsafe { mlock(memory.as_ptr().cast(), page().size()) };
        if let Err(error) = locked {
            static WARNING: Once = Once::new();
            WARNING.call_once(|| {
                eprintln!("keys could be written to swap, because they can not be locked: {error}");
            });
        }
        fill(key.as_mut_bytes());
        key
    }

    pub fn generate() -> Self {
        Self::new(|key| *key = *Zeroizing::new(<[u8; KEY]>::generate()))
    }

    pub fn as_bytes(&self) -> &[u8; KEY] {
        // SAFETY: the page is larger than a key, is initialized, and exists as long as this.
        unsafe { self.0.as_ref() }
    }

    fn as_mut_bytes(&mut self) -> &mut [u8; KEY] {
        // SAFETY: see `as_bytes`, and nothing else uses it.
        unsafe { self.0.as_mut() }
    }

    fn erase(&mut self) {
        self.as_mut_bytes().zeroize();
    }
}

impl Drop for Key {
    fn drop(&mut self) {
        self.erase();
        // SAFETY: the page was allocated for this key with the same layout, and is not used anymore. It
        // is not an error if it was not locked.
        unsafe {
            let _ = munlock(self.0.as_ptr().cast(), page().size());
            dealloc(self.0.as_ptr().cast(), page());
        }
    }
}

impl PartialEq for Key {
    fn eq(&self, other: &Self) -> bool {
        self.as_bytes().ct_eq(other.as_bytes()).into()
    }
}

impl fmt::Debug for Key {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("Key([redacted])")
    }
}

#[cfg(test)]
mod tests {
    use std::fs;

    use super::*;

    /// What the kernel knows about the memory at an address.
    fn is_locked(address: usize) -> bool {
        let maps = fs::read_to_string("/proc/self/smaps").unwrap();
        let mut in_range = false;
        for line in maps.lines() {
            let first = line.split_whitespace().next().unwrap_or_default();
            if let Some((start, end)) = first.split_once('-')
                && let (Ok(start), Ok(end)) = (
                    usize::from_str_radix(start, 16),
                    usize::from_str_radix(end, 16),
                )
            {
                in_range = (start..end).contains(&address);
            } else if in_range && first == "VmFlags:" {
                return line.split_whitespace().any(|flag| flag == "lo");
            }
        }
        panic!("the address is not in use");
    }

    #[test]
    fn is_locked_in_memory() {
        let keys = [Key::generate(), Key::generate()];
        let address = |key: &Key| key.as_bytes().as_ptr().addr();
        assert!(keys.iter().all(|key| is_locked(address(key))));
        // Each one has a page of its own, whatever the size is on this system.
        assert!(keys.iter().all(|key| address(key) % page_size() == 0));
        assert_ne!(address(&keys[0]), address(&keys[1]));
        let [first, second] = keys;
        drop(first);
        assert!(is_locked(address(&second)));
    }

    #[test]
    fn is_erased() {
        let mut key = Key::new(|key| key.fill(7));
        key.erase();
        assert_eq!(key.as_bytes(), &[0; KEY]);
    }

    #[test]
    fn debug_does_not_reveal_the_key() {
        assert_eq!(format!("{:?}", Key::generate()), "Key([redacted])");
    }

    #[test]
    fn can_be_compared() {
        let key = |byte| Key::new(|key| key.fill(byte));
        assert!(key(1) == key(1));
        assert!(key(1) != key(2));
        assert!(Key::generate() != Key::generate());
    }
}
