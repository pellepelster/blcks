//! Endpoints to read and change the settings of the modules (MODULE-6).

use std::sync::Arc;

use aide::transform::TransformOperation;
use axum::Json;
use axum::extract::State;
use axum::http::StatusCode;
use blcks_module::{Module, all_settings, module_key, module_path};
use blcks_module_cluster::SaveError;
use blcks_settings::{EnabledSetting, Setting, Settings, accept};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};

use super::{ApiError, key_value};
use crate::ApiState;
use crate::openapi::text;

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
        let (enabled, settings) = (module.enabled_setting(), module.settings());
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
#[schemars(rename = "Settings")]
pub(super) struct SettingsAnswer {
    /// By the names of the settings: true or false for a switch, otherwise a text.
    values: Map<String, Value>,
    /// Whether a secret setting has a value, by the names of the settings. The values are never sent.
    secrets: Map<String, Value>,
}

impl SettingsAnswer {
    fn new(module: &dyn Module, settings: &Settings) -> Self {
        let described = all_settings(module);
        Self {
            values: settings.public(&described),
            secrets: settings.secrets(&described),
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
    module: Arc<dyn Module>,
) -> Result<Json<SettingsAnswer>, ApiError> {
    let settings = load(&api, &*module).await?;
    Ok(Json(SettingsAnswer::new(&*module, &settings)))
}

pub(super) fn describe_read(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let summary = "The settings of the module. They can be older than the ones of other nodes";
    let operation = operation.summary(summary);
    text::<500>(operation, "The reason of an unexpected error.")
}

pub(super) async fn write(
    api: Arc<ApiState>,
    module: Arc<dyn Module>,
    changes: Changes,
) -> Result<Json<SettingsAnswer>, ApiError> {
    let invalid = |problems: Vec<String>| (StatusCode::UNPROCESSABLE_ENTITY, problems.join("\n"));
    let changes = accept(&all_settings(&*module), &changes.values);
    let changes = changes.map_err(invalid)?;
    let old = load(&api, &*module).await?;
    let new = old.with(&changes);
    let problems = module.check_settings(&old, &new).await;
    if !problems.is_empty() {
        return Err(invalid(problems));
    }
    let (module_type, id) = (module.module_type(), module.id());
    let enabled = module.enabled_setting();
    let saved = (api.settings)
        .set_settings(module_type, id, enabled, &changes)
        .await;
    saved.map_err(not_saved)?;
    // This node possibly does not know the change yet.
    Ok(Json(SettingsAnswer::new(&*module, &new)))
}

fn not_saved(error: SaveError) -> ApiError {
    match error {
        SaveError::NotSaved(error) => key_value::not_written(&error),
        SaveError::PartlySaved(_) => (StatusCode::GATEWAY_TIMEOUT, error.to_string()),
    }
}

pub(super) fn describe_write(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let mut operation = operation
        .summary("Changes some settings of the module on all nodes")
        .response_with::<200, Json<SettingsAnswer>, _>(|response| {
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
    operation = key_value::no_leader(operation);
    text::<504>(
        operation,
        "Not all settings were saved in time. A part of them is possibly saved, and the others can \
         still be saved later.",
    )
}

async fn load(api: &ApiState, module: &dyn Module) -> Result<Settings, ApiError> {
    let (module_type, id) = (module.module_type(), module.id());
    let settings = api.settings.get_settings(module_type, id).await;
    settings.map_err(|error| (StatusCode::INTERNAL_SERVER_ERROR, error.to_string()))
}

#[cfg(test)]
mod tests {
    use blcks_raft::WriteError;

    use super::*;

    #[test]
    fn tells_if_only_a_part_was_saved() {
        let error = || WriteError::NoLeader;
        let (status, _) = not_saved(SaveError::NotSaved(error()));
        assert_eq!(status, StatusCode::SERVICE_UNAVAILABLE);
        // Otherwise it would look as if nothing was changed.
        let (status, text) = not_saved(SaveError::PartlySaved(error()));
        assert_eq!(status, StatusCode::GATEWAY_TIMEOUT);
        assert!(text.contains("a part of the settings was saved"), "{text}");
    }
}
