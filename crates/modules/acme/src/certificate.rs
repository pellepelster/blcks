//! Reads certificates.

use std::io;
use std::sync::Arc;

use rustls::crypto::ring::sign::any_supported_type;
use rustls::pki_types::pem::PemObject;
use rustls::pki_types::{CertificateDer, PrivateKeyDer};
use rustls::sign::CertifiedKey;
use x509_parser::parse_x509_certificate;

use crate::state::Stored;

const MAX_PAUSE: u64 = 60 * 60;

/// One that can be used. All times are in seconds since 1970.
pub(crate) struct Certificate {
    pub(crate) stored: Stored,
    pub(crate) key: Arc<CertifiedKey>,
    pub(crate) expires_at: u64,
    /// After two thirds of its lifetime, as Let's Encrypt recommends it.
    pub(crate) renewed_at: u64,
    pub(crate) latest_renewal: u64,
    /// How long no other one is ordered, in seconds. Otherwise wrong clocks could use up all orders that the
    /// server allows.
    pub(crate) pause: u64,
}

impl Certificate {
    /// The errors contain nothing of the key.
    pub(crate) fn parse(stored: Stored) -> io::Result<Self> {
        let chain: Result<Vec<_>, _> =
            CertificateDer::pem_slice_iter(stored.chain.as_bytes()).collect();
        let chain = chain.map_err(|_| damaged("the certificate is damaged"))?;
        let key = PrivateKeyDer::from_pem_slice(stored.private_key.as_bytes());
        let key = key.map_err(|_| damaged("the key of the certificate is damaged"))?;
        let key = any_supported_type(&key);
        let key = key.map_err(|_| damaged("the key of the certificate can not be used"))?;
        let first = chain.first().ok_or(damaged("there is no certificate"))?;
        let (_, parsed) = parse_x509_certificate(first)
            .map_err(|_| damaged("the certificate can not be read"))?;
        let validity = parsed.validity();
        let [from, until] = [validity.not_before, validity.not_after]
            .map(|time| u64::try_from(time.timestamp()).unwrap_or(0));
        let lifetime = until.saturating_sub(from);
        let key = CertifiedKey::new(chain, key);
        key.keys_match()
            .map_err(|_| damaged("the key does not belong to the certificate"))?;
        Ok(Self {
            stored,
            key: Arc::new(key),
            expires_at: until,
            renewed_at: from + lifetime / 3 * 2,
            latest_renewal: from + lifetime / 6 * 5,
            pause: (lifetime / 3).min(MAX_PAUSE),
        })
    }
}

fn damaged(problem: &'static str) -> io::Error {
    io::Error::other(problem)
}
