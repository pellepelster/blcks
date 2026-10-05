package de.solidblocks.cloud.model.deployments

import de.solidblocks.base.entities.ServerId

data class DeploymentDeletionCompletion(
    val marked: Boolean,
    val servers: List<ServerId>,
) {
    companion object {
        val NOT_MARKED = DeploymentDeletionCompletion(marked = false, servers = emptyList())
    }
}
