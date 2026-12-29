//! Endpoints to read and change the settings of the modules: those of administrators (MODULE-6), and the ones
//! that each user has for themselves (SETTINGS-2).

use std::sync::Arc;

use aide::transform::TransformOperation;
use axum::Json;
use axum::extract::State;
use axum::http::StatusCode;
use blcks_authentication::Principal;
use blcks_module::{
    EnabledSetting, Module, all_admin_settings, is_enabled, module_key, module_path,
};
use blcks_module_settings::{ModuleSettingsStore, SaveError, UserSettingsStore};
use blcks_settings::{Setting, Settings, accept};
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
    /// The values are at `/v1/<path>/admin/settings`.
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
        let (enabled, settings) = (module.enabled_setting(), module.admin_settings());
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

/// The settings that each user of a module has for themselves, without their values.
#[derive(Clone, Serialize, JsonSchema)]
pub(crate) struct DescribedUserSettings {
    /// The key of the module.
    id: String,
    /// The own values are at `/v1/<path>/settings`.
    path: String,
    name: &'static str,
    description: &'static str,
    settings: &'static [&'static Setting],
}

/// Only of modules that are not turned off.
pub(super) async fn list_own(
    State(api): State<Arc<ApiState>>,
) -> Result<Json<Vec<DescribedUserSettings>>, ApiError> {
    let mut all = Vec::new();
    for module in &api.modules_with_user_settings {
        let Some(settings) = module.user_settings() else {
            continue;
        };
        let is_on = is_enabled(&**module).await;
        let is_on =
            is_on.map_err(|error| (StatusCode::INTERNAL_SERVER_ERROR, error.to_string()))?;
        if is_on != Some(false) {
            all.push(DescribedUserSettings {
                id: module_key(&**module),
                path: module_path(&**module),
                name: module.name(),
                description: settings.description,
                settings: settings.settings,
            });
        }
    }
    Ok(Json(all))
}

pub(super) fn describe_list_own(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let operation = operation
        .summary("What each user can change for themselves, without the values")
        .response_with::<200, Json<Vec<DescribedUserSettings>>, _>(|response| {
            response.description("The settings of all modules that have some and are turned on.")
        });
    text::<500>(operation, "The reason of an unexpected error.")
}

/// Several people can have the credentials, and would change the settings of each other.
const NO_ACCOUNT: &str = "Several people can use this token, so it has no settings of its own.";

/// Reads the data of this node, which can lag behind the leader.
pub(super) async fn read_own(
    store: Arc<UserSettingsStore>,
    module: Arc<dyn Module>,
    principal: Principal,
) -> Result<Json<SettingsAnswer>, ApiError> {
    let settings = load_own(&store, &principal).await?;
    Ok(Json(SettingsAnswer::new(
        &own_settings(&*module),
        &settings,
    )))
}

pub(super) fn describe_read_own(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let summary = "The own settings for the module. They can be older than the ones of other nodes";
    let operation = operation.summary(summary);
    text::<500>(operation, "The reason of an unexpected error.")
}

pub(super) async fn write_own(
    store: Arc<UserSettingsStore>,
    module: Arc<dyn Module>,
    principal: Principal,
    changes: Changes,
) -> Result<Json<SettingsAnswer>, ApiError> {
    let account = principal.account();
    let account = account.ok_or((StatusCode::FORBIDDEN, NO_ACCOUNT.to_string()))?;
    let described = own_settings(&*module);
    let changes = accept(&described, &changes.values).map_err(invalid)?;
    let new = load_own(&store, &principal).await?.with(&changes);
    let saved = store.set(account, &changes).await;
    saved.map_err(|error| key_value::not_written(&error))?;
    // This node possibly does not know the change yet.
    Ok(Json(SettingsAnswer::new(&described, &new)))
}

pub(super) fn describe_write_own(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let operation =
        operation.summary("Changes some of the own settings for the module on all nodes");
    let operation = describe_change(operation);
    let operation = text::<403>(operation, NO_ACCOUNT);
    key_value::not_changed(operation)
}

fn own_settings(module: &dyn Module) -> Vec<&'static Setting> {
    let settings = module.user_settings();
    settings.map_or(Vec::new(), |described| described.settings.to_vec())
}

/// The defaults if there is no account.
async fn load_own(store: &UserSettingsStore, principal: &Principal) -> Result<Settings, ApiError> {
    let Some(account) = principal.account() else {
        return Ok(Settings::default());
    };
    let settings = store.get(account).await;
    settings.map_err(|error| (StatusCode::INTERNAL_SERVER_ERROR, error.to_string()))
}

fn invalid(problems: Vec<String>) -> ApiError {
    (StatusCode::UNPROCESSABLE_ENTITY, problems.join("\n"))
}

#[derive(Serialize, JsonSchema)]
#[schemars(rename = "Settings")]
pub(super) struct SettingsAnswer {
    /// By the names of the settings: true or false for a switch, otherwise a text.
    values: Map<String, Value>,
    /// Whether a secret setting has a value, by the names of the settings. The values are never sent.
    secrets: Map<String, Value>,
    /// The names of the settings that the config file of this node has values for. Only the file can change
    /// them. Missing if there are none.
    #[serde(skip_serializing_if = "Vec::is_empty")]
    from_file: Vec<String>,
}

impl SettingsAnswer {
    fn new(described: &[&Setting], settings: &Settings) -> Self {
        Self {
            values: settings.public(described),
            secrets: settings.secrets(described),
            from_file: Vec::new(),
        }
    }

    fn of_module(described: &[&Setting], settings: &Settings, store: &ModuleSettingsStore) -> Self {
        let names = described.iter().map(|setting| setting.name());
        let from_file = names.filter(|name| store.is_from_file(name));
        Self {
            from_file: from_file.map(ToString::to_string).collect(),
            ..Self::new(described, settings)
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
        .summary("What an administrator can change while the nodes run, without the values")
        .response_with::<200, Json<Vec<DescribedSettings>>, _>(|response| {
            response.description("The settings of all modules that have some.")
        })
}

/// Reads the data of this node, which can lag behind the leader.
pub(super) async fn read(
    store: Arc<ModuleSettingsStore>,
    module: Arc<dyn Module>,
) -> Result<Json<SettingsAnswer>, ApiError> {
    let settings = load(&store).await?;
    Ok(Json(SettingsAnswer::of_module(
        &all_admin_settings(&*module),
        &settings,
        &store,
    )))
}

pub(super) fn describe_read(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let summary =
        "The admin settings of the module. They can be older than the ones of other nodes";
    let operation = operation.summary(summary);
    text::<500>(operation, "The reason of an unexpected error.")
}

pub(super) async fn write(
    store: Arc<ModuleSettingsStore>,
    module: Arc<dyn Module>,
    changes: Changes,
) -> Result<Json<SettingsAnswer>, ApiError> {
    let described = all_admin_settings(&*module);
    let changes = accept(&described, &changes.values);
    let changes = changes.map_err(invalid)?;
    // Only the file can change them (SETTINGS-3).
    let from_file: Vec<_> = (described.iter())
        .filter(|setting| {
            changes.contains_key(setting.name()) && store.is_from_file(setting.name())
        })
        .map(|setting| format!("{}: it is set in the config file.", setting.label()))
        .collect();
    if !from_file.is_empty() {
        return Err(invalid(from_file));
    }
    let old = load(&store).await?;
    let new = old.with(&changes);
    let problems = module.check_settings(&old, &new).await;
    if !problems.is_empty() {
        return Err(invalid(problems));
    }
    let saved = store.set(&changes).await;
    saved.map_err(not_saved)?;
    // This node possibly does not know the change yet.
    Ok(Json(SettingsAnswer::of_module(&described, &new, &store)))
}

fn not_saved(error: SaveError) -> ApiError {
    match error {
        SaveError::NotSaved(error) => key_value::not_written(&error),
        SaveError::PartlySaved(_) => (StatusCode::GATEWAY_TIMEOUT, error.to_string()),
    }
}

pub(super) fn describe_write(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let operation = operation.summary("Changes some admin settings of the module on all nodes");
    let mut operation = describe_change(operation);
    operation = key_value::no_leader(operation);
    text::<504>(
        operation,
        "Not all settings were saved in time. A part of them is possibly saved, and the others can \
         still be saved later.",
    )
}

/// What the changes of both kinds of settings have in common.
fn describe_change(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let mut operation = operation.response_with::<200, Json<SettingsAnswer>, _>(|response| {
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
    text::<500>(operation, "The reason of an unexpected error.")
}

async fn load(store: &ModuleSettingsStore) -> Result<Settings, ApiError> {
    let settings = store.get().await;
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
