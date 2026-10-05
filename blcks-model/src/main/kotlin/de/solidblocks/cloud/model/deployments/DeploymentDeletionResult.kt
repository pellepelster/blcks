package de.solidblocks.cloud.model.deployments

import de.solidblocks.base.entities.ServiceName

sealed interface DeploymentDeletionResult {
    data object Requested : DeploymentDeletionResult

    data object NotFound : DeploymentDeletionResult

    data object NotActive : DeploymentDeletionResult

    data object AlreadyRequested : DeploymentDeletionResult

    data object TakeoutPending : DeploymentDeletionResult

    data class Linked(
        val linkingService: ServiceName,
    ) : DeploymentDeletionResult
}
