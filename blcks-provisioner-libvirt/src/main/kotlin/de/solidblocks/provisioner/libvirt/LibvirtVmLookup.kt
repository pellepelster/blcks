package de.solidblocks.provisioner.libvirt

import de.solidblocks.cloud.api.resources.InfrastructureResourceLookup

class LibvirtVmLookup(
    name: String,
) : InfrastructureResourceLookup<LibvirtVmRuntime>(name, emptySet())
