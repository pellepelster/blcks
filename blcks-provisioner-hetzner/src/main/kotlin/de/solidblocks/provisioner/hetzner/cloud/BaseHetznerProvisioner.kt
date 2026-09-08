package de.solidblocks.provisioner.hetzner.cloud

import de.solidblocks.cloud.api.diff.ResourceDiffItem
import de.solidblocks.cloud.api.resources.BaseLabeledInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseLabeledInfrastructureResourceRuntime
import de.solidblocks.hetzner.cloud.HetznerApi
import de.solidblocks.provisioner.hetzner.HetznerConstants
import de.solidblocks.cloud.api.diff.createLabelDiff as createSharedLabelDiff

/**
 * The api is owned by whoever constructed it, shared across the provisioners of one run and
 * closed there - a provisioner never closes it, so one api can serve the whole set.
 */
open class BaseHetznerProvisioner(
    val api: HetznerApi,
) {
    /**
     * The shared label diff, with the labels this provider keeps for itself left out by default:
     * the hashes of what a server was created with are not declared on the resource.
     */
    fun createLabelDiff(
        resource: BaseLabeledInfrastructureResource<*>,
        runtime: BaseLabeledInfrastructureResourceRuntime,
        ignoredLabelPrefixes: List<String> = listOf(HetznerConstants.sshKeysLabel, HetznerConstants.userDataLabel),
    ): List<ResourceDiffItem> = createSharedLabelDiff(resource, runtime, ignoredLabelPrefixes)
}
