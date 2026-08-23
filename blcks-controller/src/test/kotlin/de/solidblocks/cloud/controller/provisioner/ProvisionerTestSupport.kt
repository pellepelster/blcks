package de.solidblocks.cloud.controller.provisioner

import de.solidblocks.cloud.api.ProvisionerApplyContext
import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.TestProvisionerContext
import de.solidblocks.cloud.api.endpoint.Endpoint
import de.solidblocks.cloud.provisioner.ProvisionersRegistry

/**
 * One context serving lookup, diff, apply and destroy - the provisioner passes whichever
 * flavor a step needs, and the mock provisioners only ever read lookups from it.
 */
fun testContext(vararg lookupProviders: ResourceLookupProvider<*, *>) = TestProvisionerContext(lookupProviders.toList())

/** A run that belongs to no entity: every line reaches the application log, none is recorded. */
val TEST_LOG = ActivityLogContext.loggerOnly()

/**
 * The provisioner under test, with the endpoint wait stubbed so the tests can drive the
 * "endpoint never comes up" path without real timeouts.
 */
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
