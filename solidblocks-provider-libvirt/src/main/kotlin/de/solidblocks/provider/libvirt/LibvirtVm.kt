package de.solidblocks.provider.libvirt

import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.core.lookup.SecretLookup

class LibvirtVm(
    name: String,
    val sshPrivateKey: SecretLookup<*>,
    val sshPublicKey: SecretLookup<*>,
    val cpu: Int,
    val memory: Int,
    val disk: Int,
    val image: String = LibvirtWrapper.DEFAULT_IMAGE,
    val user: String = LibvirtWrapper.DEFAULT_USER,
    val network: String = "default",
    dependsOn: Set<BaseResource> = emptySet(),
    val onCreateCallback: ((LibvirtVmRuntime) -> Unit)? = null,
) : BaseInfrastructureResource<LibvirtVmRuntime>(name, dependsOn, taintRequiresRecreate = true) {
    override val lookupType = LibvirtVmLookup::class

    override fun asLookup() = LibvirtVmLookup(name)
}
