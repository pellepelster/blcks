package de.solidblocks.cloud.model.deployments

/**
 * What [DeploymentsRepository.requestDeletion] did, or why it did nothing. Typed rather than
 * thrown so a caller maps each refusal to its own error without reading a message.
 */
sealed interface DeploymentDeletionResult {
    data object Requested : DeploymentDeletionResult

    /** Not there, or not visible with the given permissions - the two are one answer on purpose. */
    data object NotFound : DeploymentDeletionResult

    /** Superseded or already deleted: it holds no resources, so there is nothing to undeploy. */
    data object NotActive : DeploymentDeletionResult

    /** Asked for before; the request stands and the reconcile loop is on it. */
    data object AlreadyRequested : DeploymentDeletionResult

    /** A takeout of the deployment is pending or running: the export reads what the destroy would remove. */
    data object TakeoutPending : DeploymentDeletionResult

    /** A configuration version of another service links to the deployment's service. */
    data object Linked : DeploymentDeletionResult
}
