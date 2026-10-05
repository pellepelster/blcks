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
    val name: String,
    val labels: Map<String, String>,
    val serverId: ServerId,
    val serverType: ServerTypeEntity,
    val sshPublicKey: String,
    val sshPublicKeyLookup: SecretLookup<*>,
    val sshPrivateKey: SecretLookup<*>,
    val sshHostPrivateKey: String,
    val sshHostPublicKey: String,
    val sshHostPrivateKeyLookup: SecretLookup<*>,
    val sshHostPublicKeyLookup: SecretLookup<*>,
    val privateNetwork: PrivateNetworkPlacement? = null,
)

interface ServerResourcesFactory {
    val providerType: String

    val sshUser: String

    fun create(request: ServerRequest): ServerResources

    fun lookup(name: String): BaseResourceLookup<out ServerResourceRuntime>

    val hostsDns: Boolean

    fun dnsRecordResources(
        zone: String,
        recordName: String,
        serverName: String,
        labels: Map<String, String>,
    ): List<BaseInfrastructureResource<*>>

    fun firewallResources(
        name: String,
        tcpPorts: Set<Int>,
        appliedTo: Map<String, String>,
        labels: Map<String, String>,
    ): List<BaseInfrastructureResource<*>>
}
