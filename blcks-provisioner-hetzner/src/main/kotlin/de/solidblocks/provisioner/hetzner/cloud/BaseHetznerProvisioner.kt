package de.solidblocks.provisioner.hetzner.cloud

import de.solidblocks.cloud.api.diff.ResourceDiffItem
import de.solidblocks.cloud.api.resources.BaseLabeledInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseLabeledInfrastructureResourceRuntime
import de.solidblocks.hetzner.cloud.HetznerApi
import de.solidblocks.provisioner.hetzner.HetznerConstants
import de.solidblocks.cloud.api.diff.createLabelDiff as createSharedLabelDiff

open class BaseHetznerProvisioner(
    val api: HetznerApi,
) {
    fun createLabelDiff(
        resource: BaseLabeledInfrastructureResource<*>,
        runtime: BaseLabeledInfrastructureResourceRuntime,
        ignoredLabelPrefixes: List<String> = listOf(HetznerConstants.sshKeysLabel, HetznerConstants.userDataLabel),
    ): List<ResourceDiffItem> = createSharedLabelDiff(resource, runtime, ignoredLabelPrefixes)
}
