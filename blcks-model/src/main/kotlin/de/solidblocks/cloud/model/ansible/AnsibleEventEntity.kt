package de.solidblocks.cloud.model.ansible

import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.ProvisionerRunResourceId
import java.time.Instant
import java.util.UUID

data class AnsibleEventEntity(
    val id: UUID,
    val deploymentResourceId: DeploymentResourceId,
    val provisionerRunResourceId: ProvisionerRunResourceId,
    val event: String,
    val created: Instant,
)
