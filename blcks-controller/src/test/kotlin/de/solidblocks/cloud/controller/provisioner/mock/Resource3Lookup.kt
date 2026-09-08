package de.solidblocks.cloud.controller.provisioner.mock

import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.cloud.api.resources.InfrastructureServerResourceLookup

class Resource3Lookup(
    name: String,
) : BaseResourceLookup<Resource3Runtime>(name, emptySet()),
    InfrastructureServerResourceLookup<Resource3Runtime> {
    override fun logText() = "custom log text '$name'"
}
