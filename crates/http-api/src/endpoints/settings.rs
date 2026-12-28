//! Endpoints to read and change the settings of the modules (MODULE-12).

use std::sync::Arc;
use std::time::Duration;

use aide::transform::TransformOperation;
use axum::Json;
use axum::extract::State;
use axum::http::StatusCode;
use blcks_module::{Module, all_settings, module_key, module_path};
use blcks_module_cluster::StoredSettings;
use blcks_raft::WriteError;
use blcks_settings::{AllSettings, EnabledSetting, Setting, SettingValues};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};
use tokio::time::sleep;

use super::{ApiError, key_value};
use crate::ApiState;
use crate::openapi::text;

/// How often a change is tried if others change the same settings. Together, this is longer than a node
/// usually lags behind the leader.
const MAX_ATTEMPTS: usize = 10;
const RETRY_DELAY: Duration = Duration::from_millis(100);

/// The settings that a module has, without their values.
#[derive(Clone, Serialize, JsonSchema)]
pub(crate) struct DescribedSettings {
    /// The key of the module.
    id: String,
    /// The values are at `/v1/<path>/settings`.
    path: String,
    name: &'static str,
    description: &'static str,
    /// Turns the whole module on or off. Null if the module is always on.
    enabled: Option<&'static EnabledSetting>,
    /// All others.
    settings: &'static [&'static Setting],
}

pub(crate) fn describe(modules: &[Arc<dyn Module>]) -> Vec<DescribedSettings> {
    let described = |module: &Arc<dyn Module>| {
        let AllSettings { enabled, settings } = all_settings(&**module);
        if enabled.is_none() && settings.is_none() {
            return None;
        }
        Some(DescribedSettings {
            id: module_key(&**module),
            path: module_path(&**module),
            name: module.name(),
            description: settings.map_or("", |settings| settings.description),
            enabled,
            settings: settings.map_or(&[], |settings| settings.settings),
        })
    };
    modules.iter().filter_map(described).collect()
}

#[derive(Serialize, JsonSchema)]
pub(super) struct Settings {
    /// By the names of the settings: true or false for a switch, otherwise a text.
    values: Map<String, Value>,
    /// Whether a secret setting has a value, by the names of the settings. The values are never sent.
    secrets: Map<String, Value>,
}

impl From<SettingValues> for Settings {
    fn from(values: SettingValues) -> Self {
        Self {
            values: values.public(),
            secrets: values.secrets(),
        }
    }
}

#[derive(Deserialize, JsonSchema)]
#[serde(deny_unknown_fields)]
pub(super) struct Changes {
    /// By the names of the settings, also of secret ones. All others stay the same. An empty text removes
    /// a secret.
    values: Map<String, Value>,
}

pub(super) async fn list(State(api): State<Arc<ApiState>>) -> Json<Vec<DescribedSettings>> {
    Json(api.described_settings.clone())
}

pub(super) fn describe_list(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    operation
        .summary("What can be changed while the nodes run, without the values")
        .response_with::<200, Json<Vec<DescribedSettings>>, _>(|response| {
            response.description("The settings of all modules that have some.")
        })
}

/// Reads the data of this node, which can lag behind the leader.
pub(super) async fn read(
    api: Arc<ApiState>,
    module: String,
    description: AllSettings,
) -> Result<Json<Settings>, ApiError> {
    let values = load(&api, &module, description).await?;
    Ok(Json(values.values.into()))
}

pub(super) fn describe_read(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let summary = "The settings of the module. They can be older than the ones of other nodes";
    let operation = operation.summary(summary);
    text::<500>(operation, "The reason of an unexpected error.")
}

pub(super) async fn write(
    api: Arc<ApiState>,
    key: String,
    description: AllSettings,
    module: Arc<dyn Module>,
    changes: Changes,
) -> Result<Json<Settings>, ApiError> {
    let invalid = |problems: Vec<String>| (StatusCode::UNPROCESSABLE_ENTITY, problems.join("\n"));
    let mut attempts = 1;
    loop {
        let old = load(&api, &key, description).await?;
        let new = old.values.changed(&changes.values).map_err(invalid)?;
        let problems = module.check_settings(&old.values, &new).await;
        if !problems.is_empty() {
            return Err(invalid(problems));
        }
        match api.settings.write(&key, old, &new).await {
            // Others changed them, or this node did not know their last change yet.
            Err(WriteError::Changed) if attempts < MAX_ATTEMPTS => {
                attempts += 1;
                sleep(RETRY_DELAY).await;
            }
            result => {
                key_value::changed(result)?;
                // This node possibly does not know the change yet.
                return Ok(Json(new.into()));
            }
        }
    }
}

pub(super) fn describe_write(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let mut operation = operation
        .summary("Changes some settings of the module on all nodes")
        .response_with::<200, Json<Settings>, _>(|response| {
            response.description("All settings after the change, which a majority has stored.")
        });
    operation = text::<400>(operation, "The content is no JSON.");
    operation = text::<409>(
        operation,
        "Others changed the settings at the same time. Nothing was changed.",
    );
    operation = text::<413>(operation, "The content is too large.");
    operation = text::<415>(operation, "The type of the content is not JSON.");
    operation = text::<422>(
        operation,
        "What is wrong with the values, one line for each problem. Nothing was changed.",
    );
    operation = text::<500>(operation, "The reason of an unexpected error.");
    key_value::not_changed(operation)
}

async fn load(
    api: &ApiState,
    module: &str,
    description: AllSettings,
) -> Result<StoredSettings, ApiError> {
    let values = api.settings.read(module, description).await;
    values.map_err(|error| (StatusCode::INTERNAL_SERVER_ERROR, error.to_string()))
}
