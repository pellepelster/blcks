package de.solidblocks.provisioner.ansible

import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.ProvisionerRunResourceId

data class AnsibleRun(
    val notifyUrl: String,
    val notifyToken: String,
    val deploymentResourceId: DeploymentResourceId,
    val runResourceId: ProvisionerRunResourceId,
) {
    fun eventMetadata() =
        mapOf(
            DEPLOYMENT_RESOURCE_ID to deploymentResourceId.id,
            PROVISIONER_RUN_RESOURCE_ID to runResourceId.id,
        )

    companion object {
        const val DEPLOYMENT_RESOURCE_ID = "deployment-resource-id"

        const val PROVISIONER_RUN_RESOURCE_ID = "provisioner-run-resource-id"
    }
}
