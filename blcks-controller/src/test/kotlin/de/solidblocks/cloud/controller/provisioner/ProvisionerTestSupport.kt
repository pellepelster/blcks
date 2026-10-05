package de.solidblocks.cloud.controller.provisioner

import de.solidblocks.cloud.api.ProvisionerApplyContext
import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.TestProvisionerContext
import de.solidblocks.cloud.api.endpoint.Endpoint
import de.solidblocks.cloud.provisioner.ProvisionersRegistry

fun testContext(vararg lookupProviders: ResourceLookupProvider<*, *>) = TestProvisionerContext(lookupProviders.toList())

val TEST_LOG = ActivityLogContext.loggerOnly()

class TestableProvisioner(
    registry: ProvisionersRegistry,
) : Provisioner(registry) {
    var waitForEndpointResult: (Endpoint) -> Result<Unit> = { Success(Unit) }

    override suspend fun waitForEndpoint(
        it: Endpoint,
        context: ProvisionerApplyContext,
        log: ActivityLogContext,
    ) = waitForEndpointResult(it)
}
