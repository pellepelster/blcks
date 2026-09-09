package de.solidblocks.cloud.controller.provisioner

import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.ProvisionerApplyContext
import de.solidblocks.cloud.api.ProvisionerDestroyContext
import de.solidblocks.cloud.api.ProvisionerDiffContext
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.duplicate
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.has_changes
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.missing
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.parent_missing
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.tainted
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.unknown
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.up_to_date
import de.solidblocks.cloud.api.diff.logText
import de.solidblocks.cloud.api.endpoint.Endpoint
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseInfrastructureResourceRuntime
import de.solidblocks.cloud.api.resources.BaseResource
import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.cloud.api.resources.EndpointResourceRuntime
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.api.resources.hierarchicalResourceList
import de.solidblocks.cloud.provisioner.ProvisionersRegistry
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.runBlocking
import kotlin.reflect.KClass

/**
 * Rolls resource groups out: diffs every resource against its live state, destroys what
 * needs re-creating and applies the rest in dependency order.
 */
open class Provisioner(
    val registry: ProvisionersRegistry,
    /** Per-run data served to every provisioner through the contexts; see [ProvisionerRunContext]. */
    private val attributes: List<Any> = emptyList(),
) {
    private fun <T : Any> attribute(type: KClass<T>): T? = attributes.firstOrNull { type.java.isInstance(it) }?.let { type.java.cast(it) }

    private val logger = KotlinLogging.logger {}

    /**
     * Resolves one lookup on its own, outside a diff or an apply - what a health check that only
     * asks whether a resource is still there needs. Null when it is not.
     */
    fun <RuntimeType, ResourceLookupType : BaseResourceLookup<RuntimeType>> lookup(lookup: ResourceLookupType): RuntimeType? =
        lookupContext().lookup(lookup)

    // Nested lookups resolve through the registry with this same context.
    private fun lookupContext(): ProvisionerLookupContext =
        object : ProvisionerLookupContext {
            override fun <RuntimeType, ResourceLookupType : BaseResourceLookup<RuntimeType>> lookup(lookup: ResourceLookupType) =
                registry.lookup(lookup, this)
        }

    /**
     * [changed] is filled as the run's diffs complete, so a resource diffed after a parent sees
     * that the parent is not staying as it is. A lookup answers for the resource it stands for.
     */
    private fun diffContext(changed: Set<BaseInfrastructureResource<*>>): ProvisionerDiffContext {
        val lookupContext = lookupContext()
        return object : ProvisionerDiffContext {
            override fun <T : Any> attribute(type: KClass<T>) = this@Provisioner.attribute(type)

            override fun hasPendingChange(resource: BaseResource) =
                changed.any { it === resource || (resource is BaseResourceLookup<*> && resource.isLookupFor(it)) }

            override fun <RuntimeType, ResourceLookupType : BaseResourceLookup<RuntimeType>> lookup(lookup: ResourceLookupType) =
                lookupContext.lookup(lookup)
        }
    }

    private fun applyContext(): ProvisionerApplyContext {
        val lookupContext = lookupContext()
        return object : ProvisionerApplyContext {
            override fun <T : Any> attribute(type: KClass<T>) = this@Provisioner.attribute(type)

            override fun <RuntimeType, ResourceLookupType : BaseResourceLookup<RuntimeType>> lookup(lookup: ResourceLookupType) =
                lookupContext.lookup(lookup)
        }
    }

    private fun destroyContext(): ProvisionerDestroyContext {
        val lookupContext = lookupContext()
        return object : ProvisionerDestroyContext {
            override fun <T : Any> attribute(type: KClass<T>) = this@Provisioner.attribute(type)

            override fun <RuntimeType, ResourceLookupType : BaseResourceLookup<RuntimeType>> lookup(lookup: ResourceLookupType) =
                lookupContext.lookup(lookup)
        }
    }

    fun diff(resourceGroups: List<ResourceGroup>): Result<Map<ResourceGroup, List<ResourceDiff>>> =
        diff(resourceGroups, { false }, ActivityLogContext.loggerOnly())

    suspend fun apply(resources: List<BaseInfrastructureResource<*>>): Result<Unit> = applyResources(resources)

    fun apply(resourceGroupDiffs: Map<ResourceGroup, List<ResourceDiff>>): Result<Unit> =
        apply(resourceGroupDiffs, ActivityLogContext.loggerOnly())

    fun diff(
        resourceGroups: List<ResourceGroup>,
        taintCallback: (BaseInfrastructureResource<*>) -> Boolean,
        log: ActivityLogContext,
    ): Result<Map<ResourceGroup, List<ResourceDiff>>> {
        val changedResources = mutableListOf<BaseInfrastructureResource<*>>()
        val taintedResources = mutableSetOf<BaseInfrastructureResource<*>>()
        // what the diffs so far found changes for, which is what `hasPendingChange` answers from
        val pendingChanges = mutableSetOf<BaseInfrastructureResource<*>>()

        val resourceGroupDiffs =
            resourceGroups
                .map { resourceGroup ->
                    val resourceGroupLogContext = log.indent()

                    resourceGroupLogContext.info("planning changes for resource group ${resourceGroup.name}")
                    val diffLogContext = resourceGroupLogContext.indent()

                    val diffs =
                        when (
                            val result =
                                diff(
                                    resourceGroup,
                                    diffContext(pendingChanges),
                                    taintCallback,
                                    taintedResources,
                                    pendingChanges,
                                    diffLogContext,
                                )
                        ) {
                            is Error<List<ResourceDiff>> -> return Error(result.error)
                            is Success<List<ResourceDiff>> -> result.data
                        }
                    changedResources.addAll(diffs.filter { it.status != up_to_date }.map { it.resource })

                    diffs.forEach {
                        val resource = it.resource.logText()

                        when (it.status) {
                            unknown -> log.warning("could not determine status for $resource")

                            missing -> diffLogContext.info("will create $resource")

                            up_to_date -> diffLogContext.info("$resource is up-to-date")

                            has_changes -> {
                                if (it.needsRecreate()) {
                                    diffLogContext.info("$resource has breaking changes and needs to be re-created")
                                } else {
                                    diffLogContext.info("$resource has pending changes")
                                }
                                it.changes.forEach { change ->
                                    diffLogContext.indent().info("- ${change.logText()}")
                                }
                            }

                            parent_missing -> diffLogContext.info("parent resource for $resource is missing")

                            duplicate -> {
                                val message = it.duplicateErrorMessage
                                return Error(message ?: "<unknown duplicate error message for $resource>")
                            }

                            tainted -> diffLogContext.info("$resource is tainted")
                        }
                    }

                    resourceGroup to diffs
                }.toMap()

        return Success(resourceGroupDiffs)
    }

    private fun diff(
        resourceGroup: ResourceGroup,
        context: ProvisionerDiffContext,
        taintCallback: (BaseInfrastructureResource<*>) -> Boolean,
        taintedResources: MutableSet<BaseInfrastructureResource<*>>,
        pendingChanges: MutableSet<BaseInfrastructureResource<*>>,
        log: ActivityLogContext,
    ): Result<List<ResourceDiff>> =
        runBlocking {
            logger.info { "creating diff for ${resourceGroup.logText()}" }

            val resources = resourceGroup.hierarchicalResourceList().filterIsInstance<BaseInfrastructureResource<*>>()
            val result = mutableListOf<ResourceDiff>()

            val missingResources = mutableSetOf<BaseInfrastructureResource<*>>()

            for (resource in resources) {
                log.info("creating diff for ${resource.logText()}")
                val diffLog = log.indent()

                if (resource.dependsOnAnyOf(missingResources)) {
                    diffLog.debug("parent resource for ${resource.logText()} is missing, skipping diff")
                    missingResources.add(resource)
                    pendingChanges.add(resource)
                    result.add(ResourceDiff(resource, missing))
                    continue
                }

                val isAnyParentTainted =
                    resource
                        .recursiveDependsOn()
                        .filterIsInstance<BaseInfrastructureResource<*>>()
                        .any { it in taintedResources }

                val diff =
                    if (isAnyParentTainted || taintCallback.invoke(resource)) {
                        if (resource.taintable) {
                            taintedResources.add(resource)
                            ResourceDiff(resource, tainted)
                        } else {
                            log.warning("${resource.logText()} could not be tainted, manual intervention might be needed")
                            ResourceDiff(resource, up_to_date)
                        }
                    } else {
                        val diffResult =
                            try {
                                registry.diff(resource, context)
                            } catch (e: Exception) {
                                logger.error(e) { "diff failed for ${resource.logText()}" }
                                return@runBlocking Error<List<ResourceDiff>>("diff failed for ${resource.logText()} (${e.message})", e)
                            }
                        when (diffResult) {
                            is Error<ResourceDiff> -> return@runBlocking Error(diffResult.error, diffResult.cause)
                            is Success<ResourceDiff> -> diffResult.data
                        }
                    }

                if (diff.status == missing || diff.status == parent_missing) {
                    missingResources.add(resource)
                }

                // before the next resource is diffed, so one that depends on this reads it
                if (diff.status != up_to_date) {
                    pendingChanges.add(resource)
                }

                diffLog.debug("diff status for ${diff.resource.logText()} is '${diff.status}' (needsRecreate: ${diff.needsRecreate()})")
                result.add(diff)
                diffLog.debug("finished diff for ${resource.logText()}")
            }

            return@runBlocking Success(result.toList())
        }

    private suspend fun applyResources(resources: List<BaseInfrastructureResource<*>>): Result<Unit> {
        val failures =
            resources.mapNotNull { resource ->
                try {
                    @Suppress("UNCHECKED_CAST")
                    val result =
                        registry.apply(
                            resource as BaseInfrastructureResource<BaseInfrastructureResourceRuntime>,
                            applyContext(),
                        )
                    when (result) {
                        is Error<*> -> {
                            logger.error { "creating ${resource.logText()} failed: ${result.error}" }
                            resource.logText()
                        }

                        is Success<*> -> null
                    }
                } catch (e: Exception) {
                    logger.error(e) { "creating ${resource.logText()} failed" }
                    resource.logText()
                }
            }

        return if (failures.isEmpty()) {
            Success(Unit)
        } else {
            Error("failed to apply ${failures.size} resource(s): ${failures.joinToString(", ")}")
        }
    }

    fun apply(
        resourceGroupDiffs: Map<ResourceGroup, List<ResourceDiff>>,
        log: ActivityLogContext,
    ): Result<Unit> {
        val applyContext = applyContext()

        return runBlocking {
            resourceGroupDiffs.map { (resourceGroup, diffs) ->
                logger.info { "rolling out changes for ${resourceGroup.logText()}" }

                // abort before any destructive action if the group contains a duplicate
                val duplicatesDiff = diffs.firstOrNull { it.status == duplicate }
                if (duplicatesDiff != null) {
                    return@runBlocking Error<Unit>(
                        duplicatesDiff.duplicateErrorMessage ?: "<unknown error message>",
                    )
                }

                for (diffToDestroy in diffs.filter { it.needsRecreate() }) {
                    val resource = diffToDestroy.resource

                    // The other half of [BaseInfrastructureResource.preventDestroy]: the apply goes
                    // on and writes what it can in place, rather than removing a resource that is
                    // meant to outlive its group or failing a run over a change nobody asked for.
                    if (resource.preventDestroy) {
                        logger.warn { "${resource.logText()} needs to be re-created, keeping it and applying in place" }
                        log.warning("${resource.logText()} needs to be re-created, but it is never removed; applying in place")
                        continue
                    }

                    logger.info { "destroying ${resource.logText()}" }
                    log.info("destroying ${resource.logText()}")

                    if (registry.lookup(resource.asLookup(), lookupContext()) != null) {
                        val result =
                            registry.destroy(
                                resource.asLookup(),
                                destroyContext(),
                            )
                        if (!result) {
                            return@runBlocking Error("destroying ${resource.logText()} failed")
                        }
                    }
                }

                val resourcesToApply =
                    diffs
                        .filter { it.status != up_to_date && it.status != duplicate }
                        .map { it.resource }
                        .hierarchicalResourceList()
                        .filterIsInstance<BaseInfrastructureResource<BaseInfrastructureResourceRuntime>>()

                for (resource in resourcesToApply) {
                    log.info("applying ${resource.logText()}")
                    val applyLog = log.indent()

                    val result =
                        try {
                            registry.apply(
                                resource,
                                applyContext,
                            )
                        } catch (e: Exception) {
                            logger.error(e) { "creating ${resource.logText()} failed" }
                            Error<BaseInfrastructureResourceRuntime>(e.message ?: "<unknown>")
                        }

                    val runtime =
                        when (result) {
                            is Error<BaseInfrastructureResourceRuntime> -> return@runBlocking Error<Unit>(result.error)

                            is Success<BaseInfrastructureResourceRuntime> -> result.data
                        }

                    if (runtime is EndpointResourceRuntime) {
                        runtime.endpoints.forEach {
                            when (val result = waitForEndpoint(it, applyContext, applyLog)) {
                                is Error<Unit> -> return@runBlocking result
                                is Success<*> -> {}
                            }
                        }
                    }
                }
            }

            return@runBlocking Success(Unit)
        }
    }

    /**
     * Takes down everything the groups hold, dependents before what they depend on, the reverse of
     * [apply], so a dns record goes before the machine it points at.
     *
     * A resource that is not there is skipped rather than failed, because a destroy is repeated
     * until it goes through. A provisioner whose resources leave nothing a lookup finds is asked
     * anyway (see [de.solidblocks.cloud.api.DestroyableResourceProvisioner.destroysWithoutLookup]).
     *
     * A resource whose provisioner cannot destroy (see [ProvisionersRegistry.supportsDestroy]) goes
     * with what it depends on when that is destroyed in this run, and is otherwise skipped and
     * named in [skipped], so the caller can say what stays behind.
     *
     * A resource that says [BaseInfrastructureResource.preventDestroy] is kept, and so is what it
     * depends on. It is not one of [skipped]: that list is what nothing could remove, and this is
     * what blcks would not.
     *
     * Only a removal that was attempted and did not go through is an error, and it stops the run.
     */
    fun destroy(
        resourceGroups: List<ResourceGroup>,
        log: ActivityLogContext = ActivityLogContext.loggerOnly(),
        skipped: MutableList<BaseInfrastructureResource<*>> = mutableListOf(),
    ): Result<Unit> {
        val lookupContext = lookupContext()
        val destroyContext = destroyContext()

        return runBlocking {
            for (resourceGroup in resourceGroups) {
                logger.info { "destroying ${resourceGroup.logText()}" }
                log.info("destroying ${resourceGroup.logText()}")
                val destroyLog = log.indent()

                val resources =
                    resourceGroup
                        .hierarchicalResourceList()
                        .filterIsInstance<BaseInfrastructureResource<*>>()
                        .reversed()
                val destroyed = resources.filter { registry.supportsDestroy(it) }.toSet()
                val kept = keptResources(resources)

                for (resource in resources) {
                    val keeper = kept[resource]
                    if (keeper != null) {
                        if (keeper == resource) {
                            destroyLog.info("keeping ${resource.logText()}, it outlives ${resourceGroup.logText()}")
                        } else {
                            destroyLog.info("keeping ${resource.logText()}, ${keeper.logText()} stands on it")
                        }
                        continue
                    }

                    if (!registry.supportsDestroy(resource)) {
                        // Decided from the plan rather than from what went through: dependents go
                        // first, so whether the carrier is really gone is only known later - and a
                        // carrier that stays fails the run, which is retried anyway.
                        val carrier =
                            resource
                                .recursiveDependsOn()
                                .filterIsInstance<BaseInfrastructureResource<*>>()
                                .firstOrNull { it in destroyed }
                        if (carrier != null) {
                            destroyLog.info("${resource.logText()} goes with ${carrier.logText()}")
                        } else {
                            destroyLog.warning("${resource.logText()} cannot be destroyed and stays behind")
                            skipped.add(resource)
                        }
                        continue
                    }

                    if (!registry.destroysWithoutLookup(resource) && registry.lookup(resource.asLookup(), lookupContext) == null) {
                        destroyLog.info("${resource.logText()} is already gone")
                        continue
                    }

                    destroyLog.info("destroying ${resource.logText()}")
                    val destroyed =
                        try {
                            registry.destroy(resource.asLookup(), destroyContext)
                        } catch (e: Exception) {
                            logger.error(e) { "destroying ${resource.logText()} failed" }
                            false
                        }

                    if (!destroyed) {
                        destroyLog.error("destroying ${resource.logText()} failed")
                        return@runBlocking Error<Unit>("destroying ${resource.logText()} failed")
                    }
                }
            }

            Success(Unit)
        }
    }

    /**
     * The resources a destroy leaves standing, each mapped to the one that keeps it: itself when it
     * says [BaseInfrastructureResource.preventDestroy], else the kept resource that depends on it.
     *
     * A kept resource keeps what it stands on, because a destroy that took that away would leave it
     * unreachable and still paid for. The other direction is not kept: a dependent goes first, the
     * way it does in every destroy, so the writer of a retained bucket goes and the bucket stays.
     *
     * A dependency is named either by the resource itself or by a lookup for it, so both forms are
     * matched here.
     */
    private fun keptResources(
        resources: List<BaseInfrastructureResource<*>>,
    ): Map<BaseInfrastructureResource<*>, BaseInfrastructureResource<*>> {
        val kept = mutableMapOf<BaseInfrastructureResource<*>, BaseInfrastructureResource<*>>()

        for (keeper in resources.filter { it.preventDestroy }) {
            kept[keeper] = keeper

            val dependencies = keeper.recursiveDependsOn()
            resources
                .filter { candidate ->
                    dependencies.any { it == candidate || (it as? BaseResourceLookup<*>)?.isLookupFor(candidate) == true }
                }.forEach { kept.putIfAbsent(it, keeper) }
        }

        return kept
    }

    /** Nothing in the backend waits on endpoints; overridden in tests to exercise the failure path. */
    open suspend fun waitForEndpoint(
        it: Endpoint,
        context: ProvisionerApplyContext,
        log: ActivityLogContext,
    ): Result<Unit> = Success(Unit)
}

fun BaseInfrastructureResource<*>.dependsOnAnyOf(missing: Set<BaseInfrastructureResource<*>>): Boolean =
    this.dependsOn.any { dependency ->
        when (dependency) {
            is BaseInfrastructureResource<*> -> dependency in missing
            is BaseResourceLookup<*> -> missing.any { it.lookupType == dependency::class }
            else -> false
        }
    }
