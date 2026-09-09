package de.solidblocks.cloud.api.resources

import kotlin.reflect.KClass

abstract class BaseInfrastructureResource<RuntimeType>(
    name: String,
    dependsOn: Set<BaseResource>,
    val taintable: Boolean = true,
    val taintRequiresRecreate: Boolean = false,
    /**
     * Whether blcks never removes this resource. It is created and diffed like any other; only the
     * two paths that take a resource down leave it alone, and both say so in the activity log
     * rather than failing the run:
     *
     * - a destroy keeps it, and keeps what it depends on with it, because a resource that outlives
     *   its group must not be left standing on something that went;
     * - an apply that would re-create it applies in place instead, so a diff it cannot satisfy
     *   does not remove it by the back door.
     *
     * The resource is then nobody's to remove but an operator's. Set on the instance and not on
     * the type: the environment's backup bucket carries it so the backups outlive the account,
     * while the bucket of a page does not.
     */
    val preventDestroy: Boolean = false,
) : BaseResource(name, dependsOn) {
    abstract val lookupType: KClass<*>

    abstract fun asLookup(): BaseResourceLookup<*>
}

abstract class BaseLabeledInfrastructureResource<RuntimeType>(
    name: String,
    dependsOn: Set<BaseResource>,
    val labels: Map<String, String>,
    taintRequiresRecreate: Boolean = false,
    preventDestroy: Boolean = false,
) : BaseInfrastructureResource<RuntimeType>(name, dependsOn, true, taintRequiresRecreate, preventDestroy)

interface InfrastructureServerResource<RuntimeType> {
    val afterApplyCallback: ((runtime: RuntimeType) -> Unit)?
}
