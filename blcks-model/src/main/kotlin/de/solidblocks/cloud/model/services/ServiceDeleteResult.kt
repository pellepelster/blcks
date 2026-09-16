package de.solidblocks.cloud.model.services

/**
 * What [ServicesRepository.markDeleted] did, or why it did nothing. Typed rather than thrown so a
 * caller maps each refusal to its own error without reading a message.
 */
sealed interface ServiceDeleteResult {
    data object Deleted : ServiceDeleteResult

    /** Not there, or not visible with the given permissions - the two are one answer on purpose. */
    data object NotFound : ServiceDeleteResult

    /** An active deployment still runs it; deleting the service would orphan the deployment. */
    data object Deployed : ServiceDeleteResult

    /** A deployment's undeploy was requested and is not complete; its resources still exist. */
    data object Undeploying : ServiceDeleteResult

    /** A deployment is deleted, but a machine of its service environment is still being destroyed. */
    data object ServerDeleting : ServiceDeleteResult

    /** A configuration version of another service links to it; that service was configured with it. */
    data object Linked : ServiceDeleteResult
}
