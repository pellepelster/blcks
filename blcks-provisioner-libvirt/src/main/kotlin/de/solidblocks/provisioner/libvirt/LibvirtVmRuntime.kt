package de.solidblocks.provisioner.libvirt

import de.solidblocks.cloud.api.resources.BaseInfrastructureResourceRuntime

class LibvirtVmRuntime(
    val name: String,
    val running: Boolean,
    val ip: String?,
    val cpu: Int,
    val memory: Int,
    val disk: Int,
) : BaseInfrastructureResourceRuntime()
