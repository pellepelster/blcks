package de.solidblocks.cloud.model.deployments

import de.solidblocks.base.entities.ServerId

/**
 * What [DeploymentsRepository.markDeleted] did.
 *
 * [marked] is false when the row was not being deleted, or was deleted already, which is what a
 * repeated destroy run gets.
 *
 * [servers] names the machines the undeploy left without a deployment, whose delete was asked for
 * in the same transaction. The caller hands each of them to its destroy job. Empty for a service
 * type on shared infrastructure, for a machine another deployment still runs on, and for one whose
 * delete was already asked for.
 */
data class DeploymentDeletionCompletion(
    val marked: Boolean,
    val servers: List<ServerId>,
) {
    companion object {
        /** Nothing was marked, so there is nothing to destroy either. */
        val NOT_MARKED = DeploymentDeletionCompletion(marked = false, servers = emptyList())
    }
}
