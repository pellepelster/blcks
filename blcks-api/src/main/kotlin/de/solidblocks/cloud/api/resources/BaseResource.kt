package de.solidblocks.cloud.api.resources

// TODO: resources compare by identity - no equals/hashCode - while everything that resolves them
// matches on name and type (see InfrastructureResourceLookup.isLookupFor). Two lookups for one
// resource are therefore distinct to `dependsOn`, which is a Set, so the graph can carry both and
// recursiveDependsOn walks the same dependency twice. Value semantics on (name, type) would fix
// that, but would also make two resources of one name equal whatever they describe.
abstract class BaseResource(
    val name: String,
    val dependsOn: Set<BaseResource>,
) {
    /**
     * How the resource names itself wherever a person reads about it: its kind, then its [name],
     * as in `volume 'data'`.
     *
     * Every leaf writes its own, because the kind is what whoever operates the thing calls it,
     * not what its class is called. A lookup says the same word as the resource it stands for.
     *
     * `ResourceLogTextTest` renders every implementation and fails on one without this.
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
