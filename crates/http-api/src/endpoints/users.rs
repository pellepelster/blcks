//! Endpoints to manage the users.

use std::sync::Arc;

use aide::transform::TransformOperation;
use axum::Json;
use axum::http::StatusCode;
use blcks_module_users::{AddError, User, UsersModule};
use schemars::JsonSchema;
use serde::Deserialize;

use super::{ApiError, key_value};
use crate::openapi::{empty, path_parameter, text};

/// Reads the data of this node, which can lag behind the leader.
pub(super) async fn list(users: Arc<UsersModule>) -> Result<Json<Vec<User>>, ApiError> {
    let list = users.list().await;
    list.map(Json).map_err(|error| failed(&error))
}

pub(super) fn describe_list(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let operation = operation
        .summary("All users. The list can be older than the one of other nodes")
        .response_with::<200, Json<Vec<User>>, _>(|response| {
            response.description("Sorted by the email address.")
        });
    text::<500>(operation, "The reason of an unexpected error.")
}

#[derive(Deserialize, JsonSchema)]
#[serde(deny_unknown_fields)]
pub(super) struct NewUser {
    /// Upper and lower case are the same.
    email: String,
    /// Empty if the user has none.
    name: String,
}

pub(super) async fn add(
    users: Arc<UsersModule>,
    user: NewUser,
) -> Result<(StatusCode, Json<User>), ApiError> {
    let added = users.add(&user.email, &user.name).await;
    let added = added.map_err(|error| not_added(&error))?;
    Ok((StatusCode::CREATED, Json(added)))
}

pub(super) fn describe_add(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let mut operation = operation
        .summary("Adds a user on all nodes")
        .response_with::<201, Json<User>, _>(|response| {
            response.description("The new user, which a majority of the voting nodes has stored.")
        });
    operation = text::<400>(operation, "The content is no JSON.");
    operation = text::<409>(
        operation,
        "There already is a user with this address, or there are too many users.",
    );
    operation = text::<413>(operation, "The content is too large.");
    operation = text::<415>(operation, "The type of the content is not JSON.");
    operation = text::<422>(operation, "What is wrong with the address or the name.");
    operation = text::<500>(operation, "The reason of an unexpected error.");
    key_value::not_changed(operation)
}

pub(super) async fn delete(users: Arc<UsersModule>, id: String) -> Result<StatusCode, ApiError> {
    let deleted = users.delete(&id).await;
    deleted.map_err(|error| key_value::not_written(&error))?;
    Ok(StatusCode::NO_CONTENT)
}

pub(super) fn describe_delete(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let summary = "Deletes a user on all nodes. Also succeeds if there is no such user";
    let mut operation = path_parameter(operation.summary(summary), "id", "The ID of the user.");
    operation = empty::<204>(
        operation,
        "A majority of the voting nodes has stored the change.",
    );
    operation = text::<400>(operation, "The ID is not encoded correctly.");
    operation = text::<500>(operation, "The reason of an unexpected error.");
    key_value::not_changed(operation)
}

pub(super) async fn sign_out(users: Arc<UsersModule>, id: String) -> Result<StatusCode, ApiError> {
    match users.sign_out(&id).await {
        Ok(true) => Ok(StatusCode::NO_CONTENT),
        Ok(false) => Err((StatusCode::NOT_FOUND, "There is no such user.".to_string())),
        Err(error) => Err(key_value::not_written(&error)),
    }
}

pub(super) fn describe_sign_out(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let summary = "Ends all sessions of a user on all nodes";
    let mut operation = path_parameter(operation.summary(summary), "id", "The ID of the user.");
    operation = empty::<204>(
        operation,
        "A majority of the voting nodes has stored the change.",
    );
    operation = text::<400>(operation, "The ID is not encoded correctly.");
    operation = text::<404>(
        operation,
        "There is no such user, or this node does not know them yet.",
    );
    operation = text::<409>(
        operation,
        "Others changed the user at the same time. Nothing was changed.",
    );
    operation = text::<500>(operation, "The reason of an unexpected error.");
    key_value::not_changed(operation)
}

fn not_added(error: &AddError) -> ApiError {
    let status = match error {
        AddError::InvalidAddress | AddError::InvalidName => StatusCode::UNPROCESSABLE_ENTITY,
        AddError::Exists | AddError::Full => StatusCode::CONFLICT,
        AddError::NotRead(error) => return failed(error),
        AddError::NotSaved(error) => return key_value::not_written(error),
    };
    (status, error.to_string())
}

fn failed(error: &std::io::Error) -> ApiError {
    (StatusCode::INTERNAL_SERVER_ERROR, error.to_string())
}
