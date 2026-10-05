package de.solidblocks.cloud.controller.provisioner

import de.solidblocks.base.entities.DeploymentResourceId

data class AnsibleTarget(
    val deploymentResourceId: DeploymentResourceId,
    val notifyToken: String,
)
