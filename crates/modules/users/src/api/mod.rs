//! Endpoints to manage the users.

mod model;

use std::sync::Arc;

use aide::transform::TransformOperation;
use axum::Json;
use axum::extract::Path;
use axum::http::{Method, StatusCode};
use blcks_endpoint::openapi::{empty, error, json_errors, path_parameter, unexpected_error};
use blcks_endpoint::{Endpoint, Failure, Permission};
use blcks_module_cluster::{not_changed, not_written};
use blcks_problem::Problem;

use self::model::{UserRequest, UserResponse};
use crate::{AddError, MAX_USERS, UsersModule, texts};

pub(crate) fn endpoints(users: &Arc<UsersModule>) -> Vec<Endpoint> {
    use Permission::{UsersRead, UsersWrite};
    const SIGN_OUT: &str = "/accounts/{id}/sign-out";
    const LIST: &str = "/accounts";
    const ONE: &str = "/accounts/{id}";
    let (first, second, third) = (users.clone(), users.clone(), users.clone());
    let fourth = users.clone();
    let list = move || list(first);
    let add = move |Json(user)| add(second, user);
    let delete = move |Path(id)| delete(third, id);
    let sign_out = move |Path(id)| sign_out(fourth, id);
    vec![
        Endpoint::new(Method::GET, LIST, UsersRead, list, describe_list),
        Endpoint::new(Method::POST, LIST, UsersWrite, add, describe_add),
        Endpoint::new(Method::DELETE, ONE, UsersWrite, delete, describe_delete),
        Endpoint::new(
            Method::POST,
            SIGN_OUT,
            UsersWrite,
            sign_out,
            describe_sign_out,
        ),
    ]
}

/// Reads the data of this node, which can lag behind the leader.
async fn list(users: Arc<UsersModule>) -> Result<Json<Vec<UserResponse>>, Failure> {
    let list = users.list().await.map_err(Failure::unexpected)?;
    Ok(Json(list.into_iter().map(UserResponse::from).collect()))
}

fn describe_list(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let operation = operation
        .summary("All users. The list can be older than the one of other nodes")
        .response_with::<200, Json<Vec<UserResponse>>, _>(|response| {
            response.description("Sorted by the email address.")
        });
    unexpected_error(operation)
}

async fn add(
    users: Arc<UsersModule>,
    user: UserRequest,
) -> Result<(StatusCode, Json<UserResponse>), Failure> {
    let added = users.add(&user.email, &user.name).await;
    let added = added.map_err(not_added)?;
    Ok((StatusCode::CREATED, Json(added.into())))
}

fn describe_add(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let mut operation = operation
        .summary("Adds a user on all nodes")
        .response_with::<201, Json<UserResponse>, _>(|response| {
            response.description("The new user, which a majority of the voting nodes has stored.")
        });
    operation = error::<409>(
        operation,
        "There already is a user with this address, or there are too many users.",
    );
    operation = json_errors(operation, "the address or the name is not valid.");
    operation = unexpected_error(operation);
    not_changed(operation)
}

async fn delete(users: Arc<UsersModule>, id: String) -> Result<StatusCode, Failure> {
    let deleted = users.delete(&id).await;
    deleted.map_err(|error| not_written(&error))?;
    Ok(StatusCode::NO_CONTENT)
}

fn describe_delete(operation: TransformOperation<'_>) -> TransformOperation<'_> {
    let summary = "Deletes a user on all nodes. Also succeeds if there is no such user";
    let mut operation = path_parameter(operation.summary(summary), "id", "The ID of the user.");
    operation = empty::<204>(
        operation,
        "A majority of the voting nodes has stored the change.",
    );
    operation = error::<400>(operation, "The ID is not encoded correctly.");
    operation = unexpected_error(operation);
    not_changed(operation)
}

async fn sign_out(users: Arc<UsersModule>, id: String) -> Result<StatusCode, Failure> {
    match users.sign_out(&id).await {
        Ok(true) => Ok(StatusCode::NO_CONTENT),
        Ok(false) => Err(Failure::new(StatusCode::NOT_FOUND, &texts::UNKNOWN_USER)),
        Err(error) => Err(not_written(&error)),
    }
}

fn describe_sign_out(operation: TransformOperation<'_>) -> TransformOperation<'_> {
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
    not_changed(operation)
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
        AddError::NotSaved(error) => not_written(&error),
    }
}
