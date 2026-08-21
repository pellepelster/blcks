package de.solidblocks.provisioner.libvirt

import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.cloud.api.resources.InfrastructureServerResourceLookup

class LibvirtVmLookup(
    name: String,
) : BaseResourceLookup<LibvirtVmRuntime>(name, emptySet()),
    InfrastructureServerResourceLookup<LibvirtVmRuntime>
