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
    /** The server entity the machine belongs to - what the applied runtime is written back to. */
    val serverId: ServerId,
    val serverType: ServerTypeEntity,
    val sshPublicKey: String,
    val sshPublicKeyLookup: SecretLookup<*>,
    val sshPrivateKey: SecretLookup<*>,
)

interface ServerResourcesFactory {
    val providerType: String

    val sshUser: String

    fun create(request: ServerRequest): ServerResources

    fun lookup(name: String): BaseResourceLookup<out ServerResourceRuntime>

    /** What the provider contributes for an environment's network; empty when it has no such thing. */
    fun networkResources(name: String): List<BaseInfrastructureResource<*>>
}
