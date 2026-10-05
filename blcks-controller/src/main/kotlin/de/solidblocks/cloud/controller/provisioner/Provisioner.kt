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

open class Provisioner(
    val registry: ProvisionersRegistry,
    private val attributes: List<Any> = emptyList(),
) {
    private fun <T : Any> attribute(type: KClass<T>): T? = attributes.firstOrNull { type.java.isInstance(it) }?.let { type.java.cast(it) }

    private val logger = KotlinLogging.logger {}

    fun <RuntimeType, ResourceLookupType : BaseResourceLookup<RuntimeType>> lookup(lookup: ResourceLookupType): RuntimeType? =
        lookupContext().lookup(lookup)

    private fun lookupContext(): ProvisionerLookupContext =
        object : ProvisionerLookupContext {
            override fun <RuntimeType, ResourceLookupType : BaseResourceLookup<RuntimeType>> lookup(lookup: ResourceLookupType) =
                registry.lookup(lookup, this)
        }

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

                val duplicatesDiff = diffs.firstOrNull { it.status == duplicate }
                if (duplicatesDiff != null) {
                    return@runBlocking Error<Unit>(
                        duplicatesDiff.duplicateErrorMessage ?: "<unknown error message>",
                    )
                }

                for (diffToDestroy in diffs.filter { it.needsRecreate() }) {
                    val resource = diffToDestroy.resource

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
                            return@runBlocking Error("deleting ${resource.logText()} failed")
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
                        val carrier =
                            resource
                                .recursiveDependsOn()
                                .filterIsInstance<BaseInfrastructureResource<*>>()
                                .firstOrNull { it in destroyed }
                        if (carrier != null) {
                            destroyLog.info("${resource.logText()} goes with ${carrier.logText()}")
                        } else {
                            destroyLog.warning("${resource.logText()} cannot be deleted and stays behind")
                            skipped.add(resource)
                        }
                        continue
                    }

                    if (!registry.destroysWithoutLookup(resource) && registry.lookup(resource.asLookup(), lookupContext) == null) {
                        destroyLog.info("${resource.logText()} is already gone")
                        continue
                    }

                    destroyLog.info("deleting ${resource.logText()}")
                    val destroyed =
                        try {
                            registry.destroy(resource.asLookup(), destroyContext)
                        } catch (e: Exception) {
                            logger.error(e) { "destroying ${resource.logText()} failed" }
                            false
                        }

                    if (!destroyed) {
                        destroyLog.error("deleting ${resource.logText()} failed")
                        return@runBlocking Error<Unit>("deleting ${resource.logText()} failed")
                    }
                }
            }

            Success(Unit)
        }
    }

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
