package de.solidblocks.cloud.model.servers

sealed interface ServerDeletionResult {
    data object Requested : ServerDeletionResult

    data object NotFound : ServerDeletionResult

    data object NotActive : ServerDeletionResult

    data object AlreadyRequested : ServerDeletionResult

    data object HasDeployments : ServerDeletionResult
}
