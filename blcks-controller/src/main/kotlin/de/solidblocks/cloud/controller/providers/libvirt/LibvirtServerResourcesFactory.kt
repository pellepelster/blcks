package de.solidblocks.cloud.controller.providers.libvirt

import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.providers.ServerRequest
import de.solidblocks.cloud.controller.providers.ServerResources
import de.solidblocks.cloud.controller.providers.ServerResourcesFactory
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.provisioner.libvirt.LibvirtVm
import de.solidblocks.provisioner.libvirt.LibvirtVmLookup
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import org.springframework.stereotype.Component

/**
 * A libvirt domain sized from the server type. The image bakes the key in through cloud-init
 * rather than uploading it as its own resource, so both halves go to the domain: the public one to
 * install, the private one for whatever connects afterwards.
 */
@Component
class LibvirtServerResourcesFactory(
    private val serverService: ServerService,
) : ServerResourcesFactory {
    override val providerType = LibvirtProviderService.PROVIDER_TYPE

    /** The debian cloud images the domains boot create this account through cloud-init. */
    override val sshUser = LibvirtWrapper.DEFAULT_USER

    override fun create(request: ServerRequest): ServerResources {
        val vm =
            LibvirtVm(
                request.name,
                sshPrivateKey = request.sshPrivateKey,
                sshPublicKey = request.sshPublicKeyLookup,
                sshHostPrivateKey = request.sshHostPrivateKeyLookup,
                sshHostPublicKey = request.sshHostPublicKeyLookup,
                cpu = request.serverType.cpus,
                // a server type records memory in MiB, a domain is defined in GiB
                memory = (request.serverType.memory / MIB_PER_GIB).toInt().coerceAtLeast(1),
                disk = request.serverType.diskSize.toInt(),
                // every apply reports the machine's address back to the entity it belongs to,
                // which is what the health check and everything else reads it from
                afterApplyCallback = { runtime ->
                    serverService.updateIpAddresses(request.serverId, runtime.ipAddress, null, adminPermissions())
                },
            )

        return ServerResources(listOf(vm), vm.asLookup())
    }

    override fun lookup(name: String) = LibvirtVmLookup(name)

    /** A domain has an address on the host's network only, and libvirt hosts no dns. */
    override val hostsDns = false

    /**
     * A domain has an address on the host's network and no public one, so there is nothing a
     * public name could point at and libvirt hosts no dns to put it in.
     */
    override fun dnsRecordResources(
        zone: String,
        recordName: String,
        serverName: String,
        labels: Map<String, String>,
    ) = emptyList<BaseInfrastructureResource<*>>()

    /** A domain sits on the host's network, and nothing stands between that network and it. */
    override fun firewallResources(
        name: String,
        tcpPorts: Set<Int>,
        appliedTo: Map<String, String>,
        labels: Map<String, String>,
    ) = emptyList<BaseInfrastructureResource<*>>()

    companion object {
        private const val MIB_PER_GIB = 1024
    }
}
