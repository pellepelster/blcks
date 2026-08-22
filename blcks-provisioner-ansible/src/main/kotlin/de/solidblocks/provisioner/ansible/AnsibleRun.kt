package de.solidblocks.provisioner.ansible

/**
 * One provisioning run, as the events it produces describe themselves.
 *
 * [runResourceId] is minted per run, so everything one run reported can be read back together and
 * told apart from the run before it; [deploymentResourceId] says whose run it was. Both travel as
 * ansible event metadata and end up on the recorded event.
 */
data class AnsibleRun(
    val notifyUrl: String,
    val notifyToken: String,
    val deploymentResourceId: String,
    val runResourceId: String,
) {
    fun eventMetadata() =
        mapOf(
            DEPLOYMENT_RESOURCE_ID to deploymentResourceId,
            PROVISIONER_RUN_RESOURCE_ID to runResourceId,
        )

    companion object {
        const val DEPLOYMENT_RESOURCE_ID = "deployment-resource-id"

        const val PROVISIONER_RUN_RESOURCE_ID = "provisioner-run-resource-id"
    }
}
