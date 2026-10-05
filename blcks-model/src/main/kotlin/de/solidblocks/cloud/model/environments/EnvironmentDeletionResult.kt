package de.solidblocks.cloud.model.environments

sealed interface EnvironmentDeletionResult {
    data object Requested : EnvironmentDeletionResult

    data object NotFound : EnvironmentDeletionResult

    data object NotActive : EnvironmentDeletionResult

    data object AlreadyRequested : EnvironmentDeletionResult

    data object HasServers : EnvironmentDeletionResult

    data object HasDeployments : EnvironmentDeletionResult
}
