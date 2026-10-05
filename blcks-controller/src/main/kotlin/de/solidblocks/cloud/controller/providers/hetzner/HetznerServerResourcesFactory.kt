package de.solidblocks.cloud.controller.providers.hetzner

import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.providers.ServerRequest
import de.solidblocks.cloud.controller.providers.ServerResources
import de.solidblocks.cloud.controller.providers.ServerResourcesFactory
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.hetzner.cloud.model.HetznerLocation
import de.solidblocks.hetzner.cloud.model.HetznerServerType
import de.solidblocks.hetzner.cloud.resources.FirewallRuleDirection
import de.solidblocks.hetzner.cloud.resources.FirewallRuleProtocol
import de.solidblocks.hetzner.cloud.resources.HetznerFirewallRule
import de.solidblocks.provisioner.hetzner.cloud.dnsrecord.HetznerDnsRecord
import de.solidblocks.provisioner.hetzner.cloud.dnszone.HetznerDnsZoneLookup
import de.solidblocks.provisioner.hetzner.cloud.firewall.HetznerFirewall
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerSubnetLookup
import de.solidblocks.provisioner.hetzner.cloud.server.HetznerServer
import de.solidblocks.provisioner.hetzner.cloud.server.HetznerServerLookup
import de.solidblocks.provisioner.hetzner.cloud.ssh.HetznerSSHKey
import de.solidblocks.provisioner.hetzner.cloud.volume.HetznerVolume
import de.solidblocks.provisioner.hetzner.utils.ByteSize
import de.solidblocks.ssh.SshHostKeys
import org.springframework.stereotype.Component

@Component
class HetznerServerResourcesFactory(
    private val serverService: ServerService,
) : ServerResourcesFactory {
    override val providerType = HetznerCloudProviderService.PROVIDER_TYPE

    override val sshUser = "root"

    override fun create(request: ServerRequest): ServerResources {
        val sshKey = HetznerSSHKey(request.name, request.sshPublicKey, request.labels)

        val subnet = request.privateNetwork?.subnet as HetznerSubnetLookup?

        val volume =
            HetznerVolume(
                request.name,
                DEFAULT_LOCATION,
                ByteSize.fromGigabytes(DEFAULT_VOLUME_SIZE_GB),
                labels = request.labels,
            )

        val server =
            HetznerServer(
                request.name,
                DEFAULT_LOCATION,
                HetznerServerType.valueOf(
                    request.serverType.name.name
                        .lowercase(),
                ),
                userData = SshHostKeys.cloudConfigDocument(request.sshHostPrivateKey, request.sshHostPublicKey),
                sshKeys = setOf(sshKey.asLookup()),
                volumes = setOf(volume.asLookup()),
                dependsOn = setOf(sshKey, volume),
                subnet = subnet,
                privateIp = request.privateNetwork?.address,
                labels = request.labels,
                afterApplyCallback = { runtime ->
                    serverService.updateIpAddresses(request.serverId, runtime.ipAddress, null, adminPermissions())
                },
            )

        return ServerResources(listOf(sshKey, volume, server), server.asLookup())
    }

    override fun lookup(name: String) = HetznerServerLookup(name)

    override val hostsDns = true

    override fun dnsRecordResources(
        zone: String,
        recordName: String,
        serverName: String,
        labels: Map<String, String>,
    ) = listOf(
        HetznerDnsRecord(
            recordName,
            HetznerDnsZoneLookup(zone),
            listOf(HetznerServerLookup(serverName)),
            emptyList(),
            labels = labels,
        ),
    )

    override fun firewallResources(
        name: String,
        tcpPorts: Set<Int>,
        appliedTo: Map<String, String>,
        labels: Map<String, String>,
    ) = listOf(
        HetznerFirewall(
            name,
            tcpPorts.sorted().map {
                HetznerFirewallRule(
                    direction = FirewallRuleDirection.IN,
                    sourceIps = ANYWHERE,
                    protocol = FirewallRuleProtocol.TCP,
                    port = "$it",
                )
            },
            labels = labels,
            appliedToLabels = appliedTo,
        ),
    )

    companion object {
        private val ANYWHERE = listOf("0.0.0.0/0", "::/0")

        val DEFAULT_LOCATION = HetznerLocation.nbg1

        const val DEFAULT_VOLUME_SIZE_GB = 10
    }
}
