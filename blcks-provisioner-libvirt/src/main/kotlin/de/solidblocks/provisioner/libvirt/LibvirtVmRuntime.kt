package de.solidblocks.provisioner.libvirt

import de.solidblocks.cloud.api.resources.BaseInfrastructureResourceRuntime
import de.solidblocks.cloud.api.resources.ServerResourceRuntime

class LibvirtVmRuntime(
    val name: String,
    val running: Boolean,
    override val ipAddress: String?,
    val cpu: Int,
    val memory: Int,
    val disk: Int,
    /** Whether the domain was given a data disk beside its root one. */
    val hasDataDisk: Boolean = false,
) : BaseInfrastructureResourceRuntime(),
    ServerResourceRuntime {
    override val sshUser = "debian"

    /** Always the same device here: a domain is given at most one data disk, in a fixed slot. */
    override val dataVolumeDevice: String? get() = LibvirtWrapper.DATA_DISK_DEVICE.takeIf { hasDataDisk }
}
