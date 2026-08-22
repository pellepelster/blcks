package de.solidblocks.cloud.controller.providers

import de.solidblocks.base.entities.ServerId
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.cloud.api.resources.ServerResourceRuntime
import de.solidblocks.cloud.model.servertypes.ServerTypeEntity
import de.solidblocks.core.lookup.SecretLookup

/**
 * What a machine is made of at one provider: the resources to provision, and the lookup everything
 * applied on top of it resolves it through. The lookup is part of the result because only the
 * factory knows which resource in [resources] is the machine.
 */
data class ServerResources(
    val resources: List<BaseInfrastructureResource<*>>,
    val server: BaseResourceLookup<out ServerResourceRuntime>,
)

/**
 * What a service asks a provider for: a machine of [serverType]'s size, named [name], reachable
 * with the key pair minted for the server.
 *
 * The public half comes both ways because providers differ in when they need it: hetzner uploads
 * it as a resource of its own and needs [sshPublicKey] now, while a libvirt image installs it
 * through cloud-init and takes [sshPublicKeyLookup], resolved when the domain is defined. The
 * private half is always a lookup - nothing building a resource group has any use for it.
 */
data class ServerRequest(
    val name: String,
    /** The server entity the machine belongs to - what the applied runtime is written back to. */
    val serverId: ServerId,
    val serverType: ServerTypeEntity,
    val sshPublicKey: String,
    val sshPublicKeyLookup: SecretLookup<*>,
    val sshPrivateKey: SecretLookup<*>,
)

/**
 * One per provider type. A service says what machine it needs; which resources that turns into -
 * a hetzner server and the key uploaded beside it, a libvirt domain - is the provider's business,
 * so a service manager holds no provider-specific code.
 */
interface ServerResourcesFactory {
    val providerType: String

    /** The account this provider's images accept the server's key for; ssh health checks use it. */
    val sshUser: String

    fun create(request: ServerRequest): ServerResources
}
