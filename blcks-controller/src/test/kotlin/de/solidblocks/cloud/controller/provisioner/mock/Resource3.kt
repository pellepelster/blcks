package de.solidblocks.cloud.controller.provisioner.mock

import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResource

class Resource3(
    name: String,
    dependsOn: Set<BaseResource> = emptySet(),
    taintable: Boolean = true,
    taintRequiresRecreate: Boolean = false,
    preventDestroy: Boolean = false,
) : BaseInfrastructureResource<Resource3Runtime>(name, dependsOn, taintable, taintRequiresRecreate, preventDestroy) {
    override fun asLookup() = Resource3Lookup(name)

    override fun logText() = "resource3 '$name'"

    override val lookupType = Resource3Lookup::class
}
