package de.solidblocks.cloud.model.servers

/**
 * What [ServersRepository.requestDeletion] did, or why it did nothing. Typed rather than thrown so
 * a caller maps each refusal to its own error without reading a message; the shape
 * [de.solidblocks.cloud.model.deployments.DeploymentDeletionResult] set.
 */
sealed interface ServerDeletionResult {
    data object Requested : ServerDeletionResult

    /** Not there, or not visible with the given permissions - the two are one answer on purpose. */
    data object NotFound : ServerDeletionResult

    /** Already deleted: it holds no machine, so there is nothing to destroy. */
    data object NotActive : ServerDeletionResult

    /** Asked for before; the request stands and the reconcile loop is on it. */
    data object AlreadyRequested : ServerDeletionResult

    /**
     * A service is deployed on the machine. Its rollout would be destroyed with the machine, so
     * the deployment goes first - see [de.solidblocks.cloud.model.deployments.DeploymentsRepository.ACTIVE]
     * for what counts as still running there.
     */
    data object HasDeployments : ServerDeletionResult
}
