package de.solidblocks.cloud.api.resources

// TODO: resources compare by identity - no equals/hashCode - while everything that resolves them
// matches on name and type (see InfrastructureResourceLookup.isLookupFor, and the registry's
// dispatch on supportedLookupType). Two lookups for the same resource are therefore distinct to
// `dependsOn`, which is a Set: build one twice and the graph carries both, and recursiveDependsOn
// walks the same dependency more than once. Giving this value semantics on (name, type) would fix
// that, but it also makes two resources of one name equal regardless of what they describe - a
// HetznerServer of a different size among them - so it needs deciding rather than adding.
abstract class BaseResource(
    val name: String,
    val dependsOn: Set<BaseResource>,
) {
    /**
     * How the resource names itself wherever a person reads about it - a provisioning log line, an
     * activity log entry, the diff of a resource group. Its kind, then its [name]: `volume 'data'`.
     *
     * Every leaf writes its own, because the kind is a word only the leaf knows: it is what the
     * thing is called by whoever operates it, not what its class happens to be called. A lookup
     * says the same word as the resource it stands for, so the two read alike in one log.
     *
     * `ResourceLogTextTest` renders every implementation and fails when a resource is added
     * without one.
     */
    abstract fun logText(): String

    fun recursiveDependsOn(): MutableSet<BaseResource> {
        val allDependsOn = mutableSetOf<BaseResource>()
        collectDependsOn(this, allDependsOn)
        return allDependsOn
    }

    private fun collectDependsOn(
        resource: BaseResource,
        dependsOn: MutableSet<BaseResource>,
    ) {
        resource.dependsOn.forEach {
            // only recurse into newly seen dependencies, otherwise cyclic or diamond
            // dependency graphs would loop forever / be re-traversed exponentially
            if (dependsOn.add(it)) {
                collectDependsOn(it, dependsOn)
            }
        }
    }
}
