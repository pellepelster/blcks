//! The encrypted content of a file.
//!
//! It is encrypted in chunks, each followed by its tag. All chunks are full, except for the last
//! one, which is shorter and can be empty. Every file has its own key, so changed, moved and missing
//! chunks are detected, and also a file that is used in place of another one.

use std::io;
use std::ops::Range;
use std::pin::Pin;
use std::task::{Context, Poll, ready};

use blcks_encryption::Key;
use blcks_encryption::envelope::{NONCE, TAG, cipher, invalid_data};
use chacha20poly1305::aead::AeadInOut;
use chacha20poly1305::{Tag, XNonce};
use tokio::fs::File;
use tokio::io::{AsyncRead, AsyncReadExt, AsyncWriteExt, ReadBuf};
use zeroize::Zeroizing;

pub(crate) const CHUNK: usize = 64 * 1024;
pub(crate) const SEALED_CHUNK: usize = CHUNK + TAG;

/// Writes everything up to the end of the stream, and returns its size. The key must not be used for
/// any other file.
pub(crate) async fn encrypt(
    content: impl AsyncRead,
    file: &mut File,
    data_key: &Key,
) -> io::Result<u64> {
    tokio::pin!(content);
    // Reading needs some space left, otherwise the content is copied to a larger buffer, and the old
    // one is not erased.
    let mut chunk = Zeroizing::new(Vec::with_capacity(SEALED_CHUNK + 32));
    let mut size = 0;
    for index in 0.. {
        chunk.clear();
        (&mut content)
            .take(CHUNK as u64)
            .read_to_end(&mut chunk)
            .await?;
        size += chunk.len() as u64;
        let last = chunk.len() < CHUNK;
        let tag = cipher(data_key)
            .encrypt_inout_detached(&nonce(index, last), &[], chunk.as_mut_slice().into())
            .map_err(|_| io::Error::other("encryption failed"))?;
        chunk.extend_from_slice(&tag);
        file.write_all(&chunk).await?;
        if last {
            break;
        }
    }
    // Otherwise an error of the last write is lost, also if the file is synced.
    file.flush().await?;
    Ok(size)
}

/// Only returns content that is authentic.
pub struct DecryptingReader {
    file: File,
    data_key: Key,
    /// Bytes of the file that belong to chunks that were not decrypted yet.
    remaining: u64,
    next_chunk: u64,
    /// The current chunk. Never grows, so there is no other copy that is not erased.
    chunk: Zeroizing<Vec<u8>>,
    /// Part of the current chunk that is decrypted, and was not returned yet.
    available: Range<usize>,
    /// Whether the last chunk was decrypted.
    finished: bool,
}

impl DecryptingReader {
    /// The size is the one of the content, without the overhead of the encryption.
    pub(crate) async fn new(file: File, data_key: Key, size: u64) -> io::Result<Self> {
        let length = file.metadata().await?.len();
        if length != size + (size / CHUNK as u64 + 1) * TAG as u64 {
            return Err(corrupted());
        }
        Ok(Self {
            file,
            data_key,
            remaining: length,
            next_chunk: 0,
            chunk: Zeroizing::new(Vec::with_capacity(SEALED_CHUNK)),
            available: 0..0,
            finished: false,
        })
    }

    fn poll_next_chunk(&mut self, context: &mut Context<'_>) -> Poll<io::Result<()>> {
        let last = self.remaining < SEALED_CHUNK as u64;
        let length = self.remaining.min(SEALED_CHUNK as u64) as usize;
        while self.chunk.len() < length {
            let filled = self.chunk.len();
            self.chunk.resize(length, 0);
            let mut buffer = ReadBuf::new(&mut self.chunk[filled..]);
            let result = Pin::new(&mut self.file).poll_read(context, &mut buffer);
            let read = buffer.filled().len();
            self.chunk.truncate(filled + read);
            ready!(result)?;
            if read == 0 {
                return Poll::Ready(Err(corrupted()));
            }
        }

        let (content, tag) = self
            .chunk
            .split_last_chunk_mut::<TAG>()
            .ok_or_else(corrupted)?;
        self.available = 0..content.len();
        let decrypted = cipher(&self.data_key).decrypt_inout_detached(
            &nonce(self.next_chunk, last),
            &[],
            content.into(),
            &Tag::from(*tag),
        );
        if decrypted.is_err() {
            self.available = 0..0;
            return Poll::Ready(Err(corrupted()));
        }
        self.remaining -= length as u64;
        self.next_chunk += 1;
        self.finished = last;
        Poll::Ready(Ok(()))
    }
}

impl AsyncRead for DecryptingReader {
    fn poll_read(
        mut self: Pin<&mut Self>,
        context: &mut Context<'_>,
        out: &mut ReadBuf<'_>,
    ) -> Poll<io::Result<()>> {
        if self.available.is_empty() && !self.finished {
            ready!(self.poll_next_chunk(context))?;
        }
        let start = self.available.start;
        let end = self.available.end.min(start + out.remaining());
        out.put_slice(&self.chunk[start..end]);
        self.available.start = end;
        if self.available.is_empty() {
            self.available = 0..0;
            self.chunk.clear();
        }
        Poll::Ready(Ok(()))
    }
}

/// Never repeats for the same key, because every file has its own.
fn nonce(index: u64, last: bool) -> XNonce {
    let mut nonce = [0; NONCE];
    nonce[..8].copy_from_slice(&index.to_le_bytes());
    nonce[8] = last.into();
    nonce.into()
}

fn corrupted() -> io::Error {
    invalid_data("the content of the file is corrupted or was modified")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn reports_an_error_of_the_last_write() {
        let mut full = File::options().write(true).open("/dev/full").await.unwrap();
        for size in [0, 1, CHUNK, 2 * CHUNK + 1] {
            let content = vec![0; size];
            let result = encrypt(&content[..], &mut full, &Key::generate()).await;
            assert!(result.is_err(), "size {size}");
        }
    }
}
