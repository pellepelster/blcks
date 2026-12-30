//! All constants of this crate (CODE-1).

use std::time::Duration;

// Questions.

pub(crate) const TEXT_TIMEOUT: Duration = Duration::from_secs(60);
pub(crate) const TRANSCRIPTION_TIMEOUT: Duration = Duration::from_secs(90);

/// Models do not answer with nothing.
pub(crate) const NO_TEXT: &str = "<no text>";
pub(crate) const TEXT_PROMPT: &str = "Transcribe all text in this image exactly as written, in its reading order, \
                           keeping its line breaks. Answer with the transcribed text only, without any \
                           comment, description or formatting. If the image contains no text, answer \
                           with <no text>";

// The service.

pub(crate) const URL: &str = "https://openrouter.ai/api/v1";

/// About 16,000 characters, more than the text of a page. Limits what a request can cost.
pub(crate) const MAX_COMPLETION_TOKENS: u32 = 4096;

/// Far more than an answer of this many tokens needs.
pub(crate) const MAX_ANSWER_SIZE: usize = 1024 * 1024;

pub(crate) const CONNECT_TIMEOUT: Duration = Duration::from_secs(10);
pub(crate) const KEY_TIMEOUT: Duration = Duration::from_secs(10);
