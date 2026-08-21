package de.solidblocks.cloud.controller.provisioner.mock

import de.solidblocks.cloud.api.resources.BaseResourceLookup

class Resource2Lookup(
    name: String,
) : BaseResourceLookup<Resource2Runtime>(name, emptySet()) {
    override fun logText() = "custom log text '$name'"
}
