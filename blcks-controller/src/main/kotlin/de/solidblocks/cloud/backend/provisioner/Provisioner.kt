package de.solidblocks.cloud.backend.provisioner

import de.solidblocks.cloud.api.ProvisionerApplyContext
import de.solidblocks.cloud.api.ProvisionerDestroyContext
import de.solidblocks.cloud.api.ProvisionerDiffContext
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.endpoint.Endpoint
import de.solidblocks.cloud.api.log.LogContext
import de.solidblocks.cloud.api.log.TimingLogContext
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.InfrastructureResourceLookup
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.provisioner.BaseProvisioner
import io.github.oshai.kotlinlogging.KotlinLogging

class Provisioner(
    registry: ProvisionersRegistry,
) : BaseProvisioner<ProvisionerDiffContext, ProvisionerApplyContext, ProvisionerDestroyContext, ProvisionerLookupContext>(
        registry,
    ) {
    private val logger = KotlinLogging.logger {}

    val nullLogger =
        object : LogContext {
            override val indent: Int
                get() = 1

            override fun indent(): LogContext = this

            override fun unindent(): LogContext = this

            // Nothing in the backend's provisioning path asks for timings; the CLI's log
            // context is what implements them.
            override fun withTiming(): TimingLogContext =
                throw UnsupportedOperationException("the backend log context does not record timings")

            override fun info(message: String) {
                logger.info { message }
            }

            override fun warning(message: String) {
                logger.warn { message }
            }

            override fun debug(message: String) {
                logger.debug { message }
            }

            override fun error(message: String) {
                logger.error { message }
            }

            override fun success(message: String) {
                logger.info { message }
            }

            override fun bold(message: String) = message

            override fun dim(message: String) = message
        }

    fun diff(resourceGroups: List<ResourceGroup>): Result<Map<ResourceGroup, List<ResourceDiff>>> =
        super.diff(resourceGroups, { false }, nullLogger, {
            object : ProvisionerDiffContext {
            }
        })

    suspend fun apply(resources: List<BaseInfrastructureResource<*>>): Result<Unit> {
        val lookupContext =
            object : ProvisionerLookupContext {
            }

        return super.apply(resources, {
            object : ProvisionerApplyContext {
                override fun <RuntimeType, ResourceLookupType : InfrastructureResourceLookup<RuntimeType>> lookup(
                    lookup: ResourceLookupType,
                ) = registry.lookup(lookup, lookupContext)
            }
        })
    }

    fun apply(resourceGroupDiffs: Map<ResourceGroup, List<ResourceDiff>>): Result<Unit> {
        val lookupContext =
            object : ProvisionerLookupContext {
            }

        return super.apply(
            resourceGroupDiffs,
            {
                lookupContext
            },
            {
                object : ProvisionerApplyContext {
                    override fun <RuntimeType, ResourceLookupType : InfrastructureResourceLookup<RuntimeType>> lookup(
                        lookup: ResourceLookupType,
                    ) = registry.lookup(lookup, lookupContext)
                }
            },
            {
                object : ProvisionerDestroyContext {
                }
            },
            nullLogger,
        )
    }

    override suspend fun waitForEndpoint(
        it: Endpoint,
        context: ProvisionerApplyContext,
        log: LogContext,
    ): Result<Unit> = Success<Unit>(Unit)
}
