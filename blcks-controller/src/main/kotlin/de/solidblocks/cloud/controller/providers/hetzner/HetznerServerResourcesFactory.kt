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

/**
 * A hetzner server and the public key uploaded beside it. Hetzner installs keys at creation only,
 * so the key exists before the machine and is named after it.
 *
 * The server type's name is the hetzner one (`cx23`), and its cpu and memory are what that size
 * means at hetzner.
 */
@Component
class HetznerServerResourcesFactory(
    private val serverService: ServerService,
) : ServerResourcesFactory {
    override val providerType = HetznerCloudProviderService.PROVIDER_TYPE

    /** Hetzner installs the server's keys for root; its images create no other account. */
    override val sshUser = "root"

    override fun create(request: ServerRequest): ServerResources {
        val sshKey = HetznerSSHKey(request.name, request.sshPublicKey, request.labels)

        // The network of the environment comes from the network factory of this same provider, and
        // both registries are keyed by the provider type, thus the lookup is a hetzner one.
        val subnet = request.privateNetwork?.subnet as HetznerSubnetLookup?

        // Every machine gets one, because every machine has a volume storage root: the data that
        // has to survive the machine cannot live on a disk that goes with it.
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
                // The one thing the machine is told at boot: the identity it answers with, so
                // that everything connecting to it afterwards can pin the key it already holds.
                // The account and its authorized key are the ssh key resource's business.
                userData = SshHostKeys.cloudConfigDocument(request.sshHostPrivateKey, request.sshHostPublicKey),
                sshKeys = setOf(sshKey.asLookup()),
                volumes = setOf(volume.asLookup()),
                dependsOn = setOf(sshKey, volume),
                // The subnet belongs to the resource group of the environment, thus this is a
                // lookup: it resolves by name when the machine is applied. A machine applied
                // before the network of its environment exists fails here, and the next reconcile
                // cycle recovers from it.
                subnet = subnet,
                privateIp = request.privateNetwork?.address,
                labels = request.labels,
                // every apply reports the machine's address back to the entity it belongs to,
                // which is what the health check and everything else reads it from
                afterApplyCallback = { runtime ->
                    serverService.updateIpAddresses(request.serverId, runtime.ipAddress, null, adminPermissions())
                },
            )

        return ServerResources(listOf(sshKey, volume, server), server.asLookup())
    }

    override fun lookup(name: String) = HetznerServerLookup(name)

    /** Hetzner serves the dns of a zone under the same token the machines come from. */
    override val hostsDns = true

    /**
     * An A record in the zone, holding whatever public address the machine has. Hetzner serves a
     * zone's dns under the token the machines come from, so nothing else has to be registered.
     */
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

    /**
     * A hetzner firewall, attached by label selector, so a machine rebuilt under the same labels
     * gets it back. Hetzner does not filter the private network, so links between services stay
     * open whatever this lets in.
     */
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
