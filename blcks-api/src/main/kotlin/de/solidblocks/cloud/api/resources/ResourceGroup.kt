package de.solidblocks.cloud.api.resources

import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.has_changes
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.missing
import de.solidblocks.cloud.api.health.HealthCheck
import org.jgrapht.Graph
import org.jgrapht.alg.cycle.CycleDetector
import org.jgrapht.graph.DefaultDirectedGraph
import org.jgrapht.graph.DefaultEdge
import org.jgrapht.traverse.TopologicalOrderIterator
import java.util.*

fun Map<ResourceGroup, List<ResourceDiff>>.allDiffs() = this.flatMap { it.value }

fun Map<ResourceGroup, List<ResourceDiff>>.allChangedOrMissingDiffs() =
    this.allDiffs().filter {
        when (it.status) {
            missing -> true
            has_changes -> true
            else -> false
        }
    }

fun Map<ResourceGroup, List<ResourceDiff>>.allChangedOrMissingResources() = this.allChangedOrMissingDiffs().map { it.resource }

fun ResourceGroup.logText() = "resource group '$name'"

data class ResourceGroup(
    val name: String = UUID.randomUUID().toString(),
    val resources: List<BaseInfrastructureResource<*>> = ArrayList(),
    val dependsOn: Set<ResourceGroup> = emptySet(),
    val readinessHealthChecks: List<HealthCheck> = emptyList(),
) {
    init {
        // A lookup resolves to the resource of its type that carries its name, so two resources
        // of one type and name in a group are not two resources at all - whichever is found
        // first stands for both, and anything the resource itself scopes by name (the ansible
        // role markers on a machine, for one) is silently shared between them. Fail where the
        // group is built rather than let that surface as a reconcile loop that never settles.
        val duplicates =
            resources
                .groupBy { it.lookupType to it.name }
                .filterValues { it.size > 1 }
                .values
                .map { it.first() }

        require(duplicates.isEmpty()) {
            "resource group '$name' has more than one resource named the same: " +
                duplicates.joinToString(", ") { it.logText() }
        }
    }

    private val hierarchicalResources by lazy { resources.hierarchicalResourceList() }

    fun hierarchicalResourceList() = hierarchicalResources

    override fun toString(): String = name
}

fun List<BaseResource>.hierarchicalResourceList(): List<BaseResource> {
    val graph = this.createResourceGraph()

    val cycleDetector = CycleDetector(graph)
    if (cycleDetector.detectCycles()) {
        throw RuntimeException(
            "dependency cycle detected between resources: ${cycleDetector.findCycles().joinToString(", ") { it.logText() }}",
        )
    }

    val orderIterator = TopologicalOrderIterator(graph)

    val result = ArrayList<BaseResource>()
    orderIterator.forEachRemaining {
        result.add(it)
    }
    result.reverse()

    return result
}

private fun List<BaseResource>.createResourceGraph(): Graph<BaseResource, DefaultEdge> {
    val graph: Graph<BaseResource, DefaultEdge> = DefaultDirectedGraph(DefaultEdge::class.java)

    val allResources = ArrayList<BaseResource>()
    flattenModels(allResources, this)

    val infrastructureResources =
        allResources.filterIsInstance<BaseInfrastructureResource<*>>().toSet()
    val infrastructureLookupResources =
        allResources.filterIsInstance<BaseResourceLookup<*>>().toSet()

    // a lookup stands for the resource of its type that carries its name - matched the same way
    // everything else that resolves a lookup matches, so two resources sharing a lookup type in one
    // group each order behind the right one
    val lookupMappings =
        infrastructureLookupResources.associateWith { lookup ->
            infrastructureResources.firstOrNull { lookup.isLookupFor(it) }
        }
    allResources.forEach { graph.addVertex(it) }

    allResources.forEach { resource ->
        resource.dependsOn.forEach { target ->
            when (target) {
                is BaseInfrastructureResource<*> -> graph.addEdge(resource, target)
                is BaseResourceLookup<*> -> {
                    if (lookupMappings[target] != null) {
                        graph.addEdge(resource, lookupMappings[target])
                    }
                }
            }
        }
    }

    return graph
}

private fun flattenModels(
    allModels: ArrayList<BaseResource>,
    models: List<BaseResource>,
) {
    models.forEach { model ->
        if (!allModels.contains(model)) {
            allModels.add(model)
            flattenModels(allModels, model.dependsOn.toList())
        }
    }
}
