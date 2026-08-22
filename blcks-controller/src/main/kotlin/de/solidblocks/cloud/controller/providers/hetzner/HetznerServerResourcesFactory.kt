package de.solidblocks.cloud.controller.providers.hetzner

import de.solidblocks.cloud.controller.providers.ServerRequest
import de.solidblocks.cloud.controller.providers.ServerResources
import de.solidblocks.cloud.controller.providers.ServerResourcesFactory
import de.solidblocks.hetzner.cloud.model.HetznerLocation
import de.solidblocks.hetzner.cloud.model.HetznerServerType
import de.solidblocks.provisioner.hetzner.cloud.server.HetznerServer
import de.solidblocks.provisioner.hetzner.cloud.ssh.HetznerSSHKey
import org.springframework.stereotype.Component

/**
 * A hetzner server and the public key uploaded beside it: hetzner installs keys only at creation,
 * so the key has to exist before the machine and is named after it.
 *
 * The server type's name is the hetzner one (`cx23`); its cpu and memory are what the size means
 * at hetzner, not something to be asked for separately.
 */
@Component
class HetznerServerResourcesFactory : ServerResourcesFactory {
    override val providerType = HetznerCloudProviderService.PROVIDER_TYPE

    override fun create(request: ServerRequest): ServerResources {
        val sshKey = HetznerSSHKey(request.name, request.sshPublicKey, emptyMap())

        val server =
            HetznerServer(
                request.name,
                DEFAULT_LOCATION,
                HetznerServerType.valueOf(
                    request.serverType.name.name
                        .lowercase(),
                ),
                userData = "",
                sshKeys = setOf(sshKey.asLookup()),
                dependsOn = setOf(sshKey),
            )

        return ServerResources(listOf(sshKey, server), server.asLookup())
    }

    companion object {
        val DEFAULT_LOCATION = HetznerLocation.nbg1
    }
}
