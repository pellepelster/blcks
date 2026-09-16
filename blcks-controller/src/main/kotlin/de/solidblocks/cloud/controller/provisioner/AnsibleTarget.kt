package de.solidblocks.cloud.controller.provisioner

import de.solidblocks.base.entities.DeploymentResourceId

/**
 * What a job knows about the ansible side of its run: whose deployment it is, and the api token
 * (`<resourceId>:<secret>`, see `ServerService.apiToken`) the machine authenticates its event
 * callbacks with. The run's own id is not here - that is minted by
 * [ProvisionerFactory] when the provisioner is built, which is what makes it per run.
 */
data class AnsibleTarget(
    val deploymentResourceId: DeploymentResourceId,
    val notifyToken: String,
)
