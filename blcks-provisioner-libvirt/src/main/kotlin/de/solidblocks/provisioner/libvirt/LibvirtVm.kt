package de.solidblocks.provisioner.libvirt

import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.cloud.api.resources.InfrastructureServerResource
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.provisioner.libvirt.LibvirtWrapper.Companion.DEFAULT_IMAGE
import de.solidblocks.provisioner.libvirt.LibvirtWrapper.Companion.DEFAULT_USER

class LibvirtVm(
    name: String,
    val sshPrivateKey: SecretLookup<*>,
    val sshPublicKey: SecretLookup<*>,
    val sshHostPrivateKey: SecretLookup<*>,
    val sshHostPublicKey: SecretLookup<*>,
    val cpu: Int,
    val memory: Int,
    val disk: Int,
    val dataDisk: Int = DEFAULT_DATA_DISK_GIB,
    val image: String = DEFAULT_IMAGE,
    val user: String = DEFAULT_USER,
    val network: String = "default",
    dependsOn: Set<BaseResource> = emptySet(),
    override val afterApplyCallback: ((LibvirtVmRuntime) -> Unit)? = null,
) : BaseInfrastructureResource<LibvirtVmRuntime>(name, dependsOn, taintRequiresRecreate = true),
    InfrastructureServerResource<LibvirtVmRuntime> {
    override val lookupType = LibvirtVmLookup::class

    override fun asLookup() = LibvirtVmLookup(name)

    override fun logText() = "vm '$name'"

    companion object {
        const val DEFAULT_DATA_DISK_GIB = 10
    }
}
