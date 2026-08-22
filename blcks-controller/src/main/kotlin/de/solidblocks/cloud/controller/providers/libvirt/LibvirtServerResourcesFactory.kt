package de.solidblocks.cloud.controller.providers.libvirt

import de.solidblocks.cloud.controller.providers.ServerRequest
import de.solidblocks.cloud.controller.providers.ServerResources
import de.solidblocks.cloud.controller.providers.ServerResourcesFactory
import de.solidblocks.provisioner.libvirt.LibvirtVm
import org.springframework.stereotype.Component

/**
 * A libvirt domain sized from the server type. The image bakes the key in through cloud-init
 * rather than uploading it as its own resource, so both halves go to the domain: the public one to
 * install, the private one for whatever connects afterwards.
 */
@Component
class LibvirtServerResourcesFactory : ServerResourcesFactory {
    override val providerType = LibvirtProviderService.PROVIDER_TYPE

    override fun create(request: ServerRequest): ServerResources {
        val vm =
            LibvirtVm(
                request.name,
                sshPrivateKey = request.sshPrivateKey,
                sshPublicKey = request.sshPublicKeyLookup,
                cpu = request.serverType.cpus,
                // a server type records memory in MiB, a domain is defined in GiB
                memory = (request.serverType.memory / MIB_PER_GIB).toInt().coerceAtLeast(1),
                disk = request.serverType.diskSize.toInt(),
            )

        return ServerResources(listOf(vm), vm.asLookup())
    }

    companion object {
        private const val MIB_PER_GIB = 1024
    }
}
