//! Whether a module works (MODULE-4, CODE-2).

use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use serde_json::Value;

/// Ordered from the best to the worst.
#[derive(
    Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Serialize, Deserialize, JsonSchema,
)]
#[serde(rename_all = "snake_case")]
pub enum HealthStatus {
    Healthy,
    /// It works, but with limits.
    Degraded,
    Unavailable,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct Health {
    pub status: HealthStatus,
    // MODULE-4
    /// Different for each module. Never contains secrets or stored content.
    pub details: Value,
}

impl Health {
    pub fn new(status: HealthStatus, details: impl Serialize) -> Self {
        let details = serde_json::to_value(details)
            .unwrap_or_else(|error| Value::String(format!("no details: {error}")));
        Self { status, details }
    }

    /// Degraded if there is a problem, which the details explain. Otherwise healthy.
    pub fn degraded_if(has_problem: bool, details: impl Serialize) -> Self {
        let status = if has_problem {
            HealthStatus::Degraded
        } else {
            HealthStatus::Healthy
        };
        Self::new(status, details)
    }
}

#[cfg(test)]
mod tests {
    use serde_json::json;

    use super::*;

    #[test]
    fn module_4_details_can_have_any_structure() {
        #[derive(Serialize)]
        struct Details {
            files: u64,
        }
        let health = Health::new(HealthStatus::Degraded, Details { files: 3 });
        let expected = json!({ "status": "degraded", "details": { "files": 3 } });
        assert_eq!(serde_json::to_value(health).unwrap(), expected);
    }

    #[test]
    fn module_4_a_problem_degrades() {
        for (has_problem, expected) in [
            (true, HealthStatus::Degraded),
            (false, HealthStatus::Healthy),
        ] {
            let health = Health::degraded_if(has_problem, 1);
            assert_eq!(health, Health::new(expected, 1));
        }
    }

    #[test]
    fn module_4_the_worst_status_is_the_highest() {
        use HealthStatus::*;
        assert_eq!(
            [Healthy, Unavailable, Degraded].iter().max(),
            Some(&Unavailable)
        );
        assert_eq!([Degraded, Healthy].iter().max(), Some(&Degraded));
    }
}
