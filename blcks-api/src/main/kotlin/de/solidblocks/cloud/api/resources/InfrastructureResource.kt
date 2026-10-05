package de.solidblocks.cloud.api.resources

import kotlin.reflect.KClass

abstract class BaseInfrastructureResource<RuntimeType>(
    name: String,
    dependsOn: Set<BaseResource>,
    val taintable: Boolean = true,
    val taintRequiresRecreate: Boolean = false,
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
