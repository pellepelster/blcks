package de.solidblocks.cloud.controller.provisioner.mock

import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResource

class Resource1(
    name: String,
    val diffBehaviour: DiffBehaviour,
    dependsOn: Set<BaseResource> = emptySet(),
    val applyBehaviour: ApplyBehaviour = ApplyBehaviour.succeed,
    taintable: Boolean = true,
    taintRequiresRecreate: Boolean = false,
    preventDestroy: Boolean = false,
) : BaseInfrastructureResource<Resource1Runtime>(name, dependsOn, taintable, taintRequiresRecreate, preventDestroy) {
    override fun asLookup() = Resource1Lookup(name)

    override fun logText() = "resource1 '$name'"

    override val lookupType = Resource1Lookup::class
}
