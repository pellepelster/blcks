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

@Component
class LibvirtServerResourcesFactory(
    private val serverService: ServerService,
) : ServerResourcesFactory {
    override val providerType = LibvirtProviderService.PROVIDER_TYPE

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
                memory = (request.serverType.memory / MIB_PER_GIB).toInt().coerceAtLeast(1),
                disk = request.serverType.diskSize.toInt(),
                afterApplyCallback = { runtime ->
                    serverService.updateIpAddresses(request.serverId, runtime.ipAddress, null, adminPermissions())
                },
            )

        return ServerResources(listOf(vm), vm.asLookup())
    }

    override fun lookup(name: String) = LibvirtVmLookup(name)

    override val hostsDns = false

    override fun dnsRecordResources(
        zone: String,
        recordName: String,
        serverName: String,
        labels: Map<String, String>,
    ) = emptyList<BaseInfrastructureResource<*>>()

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
