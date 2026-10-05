package de.solidblocks.cloud.api.resources

abstract class BaseResource(
    val name: String,
    val dependsOn: Set<BaseResource>,
) {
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
            if (dependsOn.add(it)) {
                collectDependsOn(it, dependsOn)
            }
        }
    }
}
