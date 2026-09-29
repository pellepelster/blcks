package de.solidblocks.cloud.controller.providers

import de.solidblocks.base.entities.ServerId
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.cloud.api.resources.ServerResourceRuntime
import de.solidblocks.cloud.model.servertypes.ServerTypeEntity
import de.solidblocks.core.lookup.SecretLookup

data class ServerResources(
    val resources: List<BaseInfrastructureResource<*>>,
    val server: BaseResourceLookup<out ServerResourceRuntime>,
)

data class ServerRequest(
    /**
     * What the machine is named at the provider - [de.solidblocks.cloud.model.ModelConstants.serverResourceName],
     * made of resource ids. The readable name of the machine travels in [labels] instead.
     */
    val name: String,
    /** What the machine and everything made beside it is labeled with at the provider. */
    val labels: Map<String, String>,
    /** The server entity the machine belongs to - what the applied runtime is written back to. */
    val serverId: ServerId,
    val serverType: ServerTypeEntity,
    val sshPublicKey: String,
    val sshPublicKeyLookup: SecretLookup<*>,
    val sshPrivateKey: SecretLookup<*>,
    /**
     * The identity the machine answers with, minted with the server and installed on its first boot
     * by cloud-init.
     *
     * Both halves arrive as a value and as a lookup, because the providers need them at different
     * moments: hetzner installs the identity through user data, which is hashed to diff it, while a
     * libvirt domain resolves its secrets when the domain is created.
     */
    val sshHostPrivateKey: String,
    val sshHostPublicKey: String,
    val sshHostPrivateKeyLookup: SecretLookup<*>,
    val sshHostPublicKeyLookup: SecretLookup<*>,
    /**
     * Where the machine sits in the private network of its environment; null for a provider that
     * has none. See [PrivateNetworkPlacement] - both halves are what blcks wants, not what a
     * machine reports.
     */
    val privateNetwork: PrivateNetworkPlacement? = null,
)

interface ServerResourcesFactory {
    val providerType: String

    val sshUser: String

    fun create(request: ServerRequest): ServerResources

    fun lookup(name: String): BaseResourceLookup<out ServerResourceRuntime>

    /**
     * Whether the provider hosts dns, and so whether a service on one of its machines can be
     * reached under a name. False makes [dnsRecordResources] empty. Stated on its own, so a caller
     * asking the question need not build the resources.
     */
    val hostsDns: Boolean

    /**
     * What the provider contributes to publish [recordName], relative to the dns zone [zone], as
     * the address of the machine [serverName]. Empty when the provider hosts no dns.
     *
     * The address is not passed in: it belongs to the machine, which the server's own group
     * provisions. The record resolves it through a lookup, so the name follows a rebuilt machine.
     */
    fun dnsRecordResources(
        zone: String,
        recordName: String,
        serverName: String,
        labels: Map<String, String>,
    ): List<BaseInfrastructureResource<*>>

    /**
     * A firewall named [name] that lets [tcpPorts] in from anywhere, on every machine that carries
     * all of [appliedTo]. Empty when the provider has no firewall in front of its machines.
     *
     * It only adds to what the platform lets in: port 22 and icmp come from a firewall the
     * platform's own terraform applies to every tenant server, and the provider joins the rules of
     * all firewalls on a machine.
     */
    fun firewallResources(
        name: String,
        tcpPorts: Set<Int>,
        appliedTo: Map<String, String>,
        labels: Map<String, String>,
    ): List<BaseInfrastructureResource<*>>
}
