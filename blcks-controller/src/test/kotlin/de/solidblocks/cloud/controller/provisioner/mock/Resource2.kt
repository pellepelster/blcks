package de.solidblocks.cloud.controller.provisioner.mock

import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResource

// Entry names read as prose in the test names, so they keep their lowercase casing.
@Suppress("ktlint:standard:enum-entry-name-case")
enum class DiffBehaviour {
    error_on_diff,
    unknown_on_diff,
    throw_exception_on_diff,
    force_recreate_change,
    change_no_recreate,
    parent_missing_on_diff,
    duplicate_on_diff,
    up_to_date_or_missing,
}

// Entry names read as prose in the test names, so they keep their lowercase casing.
@Suppress("ktlint:standard:enum-entry-name-case")
enum class ApplyBehaviour {
    succeed,
    error_on_apply,
    throw_exception_on_apply,
}

class Resource2(
    name: String,
    val diffBehaviour: DiffBehaviour,
    dependsOn: Set<BaseResource> = emptySet(),
    val applyBehaviour: ApplyBehaviour = ApplyBehaviour.succeed,
    taintable: Boolean = true,
    taintRequiresRecreate: Boolean = false,
    preventDestroy: Boolean = false,
) : BaseInfrastructureResource<Resource2Runtime>(name, dependsOn, taintable, taintRequiresRecreate, preventDestroy) {
    override fun asLookup() = Resource2Lookup(name)

    override fun logText() = "resource2 '$name'"

    override val lookupType = Resource2Lookup::class
}
