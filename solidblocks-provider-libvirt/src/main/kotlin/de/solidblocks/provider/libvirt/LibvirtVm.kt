package de.solidblocks.provider.libvirt

import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResource

class LibvirtVm(
    name: String,
    val cpu: Int,
    val memory: Int,
    val disk: Int,
    val image: String = LibVirtWrapper.DEFAULT_IMAGE,
    val user: String = LibVirtWrapper.DEFAULT_USER,
    val network: String = "default",
    dependsOn: Set<BaseResource> = emptySet(),
) : BaseInfrastructureResource<LibvirtVmRuntime>(name, dependsOn, taintRequiresRecreate = true) {
    override val lookupType = LibvirtVmLookup::class

    override fun asLookup() = LibvirtVmLookup(name)
}
