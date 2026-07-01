package de.solidblocks.cloud.backend.provisioner

import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.endpoint.Endpoint
import de.solidblocks.cloud.api.log.LogContext
import de.solidblocks.cloud.api.log.TimingLogContext
import de.solidblocks.cloud.api.resources.*
import de.solidblocks.cloud.backend.api.ProvisionerApplyContext
import de.solidblocks.cloud.backend.api.ProvisionerDestroyContext
import de.solidblocks.cloud.backend.api.ProvisionerDiffContext
import de.solidblocks.cloud.backend.api.ProvisionerLookupContext
import de.solidblocks.cloud.provisioner.BaseProvisioner
import io.github.oshai.kotlinlogging.KotlinLogging

class Provisioner(registry: ProvisionersRegistry) :
    BaseProvisioner<ProvisionerDiffContext, ProvisionerApplyContext, ProvisionerDestroyContext, ProvisionerLookupContext>(
        registry
    ) {

    private val logger = KotlinLogging.logger {}

    fun diff(
        resourceGroups: List<ResourceGroup>,
        taintCallback: (BaseInfrastructureResource<*>) -> Boolean,
        log: LogContext
    ): Result<Map<ResourceGroup, List<ResourceDiff>>> =
        super.diff(resourceGroups, taintCallback, log, {
            object : ProvisionerDiffContext {
            }
        })

    suspend fun apply(resources: List<BaseInfrastructureResource<*>>, context: ProvisionerApplyContext) =
        super.apply(resources, {
            context
        })

    fun apply(
        resourceGroupDiffs: Map<ResourceGroup, List<ResourceDiff>>,
    ): Result<Unit> {
        return super.apply(
            resourceGroupDiffs, {
                object : ProvisionerLookupContext {
                }
            }, {
                object : ProvisionerApplyContext {
                }
            }, {
                object : ProvisionerDestroyContext {
                }
            }, object : LogContext {
                override val indent: Int
                    get() = TODO("Not yet implemented")

                override fun indent(): LogContext {
                    TODO("Not yet implemented")
                }

                override fun unindent(): LogContext {
                    TODO("Not yet implemented")
                }

                override fun withTiming(): TimingLogContext {
                    TODO("Not yet implemented")
                }

                override fun info(message: String) {
                    TODO("Not yet implemented")
                }

                override fun warning(message: String) {
                    TODO("Not yet implemented")
                }

                override fun debug(message: String) {
                    TODO("Not yet implemented")
                }

                override fun error(message: String) {
                    TODO("Not yet implemented")
                }

                override fun success(message: String) {
                    TODO("Not yet implemented")
                }

                override fun bold(message: String): String {
                    TODO("Not yet implemented")
                }

                override fun dim(message: String): String {
                    TODO("Not yet implemented")
                }
            }
        )
    }

    override suspend fun waitForEndpoint(
        it: Endpoint,
        context: ProvisionerApplyContext,
        log: LogContext
    ): Result<Unit> {
        return Success<Unit>(Unit)
    }
}
