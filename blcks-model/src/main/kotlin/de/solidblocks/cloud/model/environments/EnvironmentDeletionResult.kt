package de.solidblocks.cloud.model.environments

/**
 * What [EnvironmentsRepository.requestDeletion] did, or why it did nothing. Typed rather than
 * thrown so a caller maps each refusal to its own error without reading a message; the shape
 * [de.solidblocks.cloud.model.deployments.DeploymentDeletionResult] set.
 */
sealed interface EnvironmentDeletionResult {
    data object Requested : EnvironmentDeletionResult

    /** Not there, or not visible with the given permissions - the two are one answer on purpose. */
    data object NotFound : EnvironmentDeletionResult

    /** Already deleted: it holds nothing, so there is nothing to destroy. */
    data object NotActive : EnvironmentDeletionResult

    /** Asked for before; the request stands and the reconcile loop is on it. */
    data object AlreadyRequested : EnvironmentDeletionResult

    /** A machine still belongs to the environment. Every server goes before the environment does. */
    data object HasServers : EnvironmentDeletionResult

    /** A service is still deployed into the environment; the deployment goes first. */
    data object HasDeployments : EnvironmentDeletionResult
}
