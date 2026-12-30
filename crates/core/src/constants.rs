//! All constants of this crate (CODE-1).

use std::time::Duration;

// Progress.

/// How often the progress is printed. Nothing is printed for work that takes less time.
pub(crate) const INTERVAL: Duration = Duration::from_secs(2);

// The registry.

/// Modules that need longer to report their health are unavailable.
pub(crate) const HEALTH_TIMEOUT: Duration = Duration::from_secs(5);

// Private files.

/// Extension of files that are not complete yet.
pub const TEMPORARY: &str = "tmp";
