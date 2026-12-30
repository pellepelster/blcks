//! Endpoints to manage the users.

use std::sync::Arc;

use aide::transform::TransformOperation;
use axum::Json;
use axum::http::StatusCode;
use blcks_module_users::{AddError, MAX_USERS, User, UsersModule, texts};
use blcks_problem::Problem;
use schemars::JsonSchema;
use serde::Deserialize;

use super::key_value;
use crate::failure::Failure;
use crate::openapi::{empty, error, json_errors, path_parameter, unexpected_error};

/// Reads the data of this node, which can lag behind the leader.
pub(super) async fn list(users: Arc<UsersModule>) -> Result<Json<Vec<User>>, Failure> {
    let list = users.list().await;
    list.map(Json).map_err(Failure::unexpected)
}

pub(super) fn describe_list(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let operation = operation
        .summary("All users. The list can be older than the one of other nodes")
        .response_with::<200, Json<Vec<User>>, _>(|response| {
            response.description("Sorted by the email address.")
        });
    unexpected_error(operation)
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
) -> Result<(StatusCode, Json<User>), Failure> {
    let added = users.add(&user.email, &user.name).await;
    let added = added.map_err(not_added)?;
    Ok((StatusCode::CREATED, Json(added)))
}

pub(super) fn describe_add(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let mut operation = operation
        .summary("Adds a user on all nodes")
        .response_with::<201, Json<User>, _>(|response| {
            response.description("The new user, which a majority of the voting nodes has stored.")
        });
    operation = error::<409>(
        operation,
        "There already is a user with this address, or there are too many users.",
    );
    operation = json_errors(operation, "the address or the name is not valid.");
    operation = unexpected_error(operation);
    key_value::not_changed(operation)
}

pub(super) async fn delete(users: Arc<UsersModule>, id: String) -> Result<StatusCode, Failure> {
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
    operation = error::<400>(operation, "The ID is not encoded correctly.");
    operation = unexpected_error(operation);
    key_value::not_changed(operation)
}

pub(super) async fn sign_out(users: Arc<UsersModule>, id: String) -> Result<StatusCode, Failure> {
    match users.sign_out(&id).await {
        Ok(true) => Ok(StatusCode::NO_CONTENT),
        Ok(false) => Err(Failure::new(StatusCode::NOT_FOUND, &texts::UNKNOWN_USER)),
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
    operation = error::<400>(operation, "The ID is not encoded correctly.");
    operation = error::<404>(
        operation,
        "There is no such user, or this node does not know them yet.",
    );
    operation = error::<409>(
        operation,
        "Others changed the user at the same time. Nothing was changed.",
    );
    operation = unexpected_error(operation);
    key_value::not_changed(operation)
}

fn not_added(error: AddError) -> Failure {
    match error {
        AddError::Invalid(problems) => Failure::of_values(problems),
        AddError::Exists => Failure::new(StatusCode::CONFLICT, &texts::USER_EXISTS),
        AddError::Full => {
            let problem = Problem::from(&texts::TOO_MANY_USERS).with(MAX_USERS);
            Failure::new(StatusCode::CONFLICT, problem)
        }
        AddError::NotRead(error) => Failure::unexpected(error),
        AddError::NotSaved(error) => key_value::not_written(&error),
    }
}
