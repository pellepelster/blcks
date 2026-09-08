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
    /**
     * The identity the domain answers with. Both halves: the private one is installed by
     * cloud-init on the first boot, the public one is what everything connecting to the domain
     * pins - starting with the wrapper's own wait for ssh to come up.
     */
    val sshHostPrivateKey: SecretLookup<*>,
    val sshHostPublicKey: SecretLookup<*>,
    val cpu: Int,
    val memory: Int,
    val disk: Int,
    /**
     * Size in GiB of the second disk the machine's volume storage is mounted from. Every machine
     * has one: the data that has to survive the machine cannot live on a disk that goes with it
     * (see doc/architecture/STORAGE.md).
     */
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
        /** Size of the data disk every machine's volume storage is mounted from. */
        const val DEFAULT_DATA_DISK_GIB = 10
    }
}
