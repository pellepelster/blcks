package de.solidblocks.cloud.model.ansible

import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.ProvisionerRunResourceId
import java.time.Instant
import java.util.UUID

/**
 * One event an ansible run reported, kept as the plugin sent it. [event] is the raw json, because
 * what is worth reading out of it is not settled. The two ids arrive as strings in the metadata and
 * are typed on the way in, so a reader speaks the ids of the run that produced them.
 */
data class AnsibleEventEntity(
    val id: UUID,
    val deploymentResourceId: DeploymentResourceId,
    val provisionerRunResourceId: ProvisionerRunResourceId,
    val event: String,
    val created: Instant,
)
