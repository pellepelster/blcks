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
    val hasDataDisk: Boolean = false,
) : BaseInfrastructureResourceRuntime(),
    ServerResourceRuntime {
    override val sshUser = "debian"

    override val dataVolumeDevice: String? get() = LibvirtWrapper.DATA_DISK_DEVICE.takeIf { hasDataDisk }
}
