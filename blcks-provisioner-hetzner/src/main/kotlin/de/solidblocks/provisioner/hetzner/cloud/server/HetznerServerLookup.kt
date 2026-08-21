package de.solidblocks.provisioner.hetzner.cloud.server

import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.cloud.api.resources.InfrastructureServerResourceLookup

class HetznerServerLookup(
    name: String,
    dependsOn: Set<BaseResource> = emptySet(),
) : BaseResourceLookup<HetznerServerRuntime>(name, dependsOn),
    InfrastructureServerResourceLookup<HetznerServerRuntime> {
    override fun logText() = "server '$name'"
}
