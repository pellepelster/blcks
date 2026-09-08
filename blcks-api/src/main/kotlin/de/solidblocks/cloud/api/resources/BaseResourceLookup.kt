package de.solidblocks.cloud.api.resources

abstract class BaseResourceLookup<RuntimeType>(
    name: String,
    dependsOn: Set<BaseResource>,
) : BaseResource(name, dependsOn),
    InfrastructureResourceLookup<RuntimeType> {
    fun isLookupFor(resource: BaseInfrastructureResource<*>) = resource.lookupType == this::class && resource.name == name
}

interface InfrastructureResourceLookup<RuntimeType>

interface InfrastructureServerResourceLookup<RuntimeType : ServerResourceRuntime> : InfrastructureResourceLookup<RuntimeType>
