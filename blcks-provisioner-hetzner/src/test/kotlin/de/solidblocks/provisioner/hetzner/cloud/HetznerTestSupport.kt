package de.solidblocks.provisioner.hetzner.cloud

import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.TestProvisionerContext
import de.solidblocks.cloud.api.diff.ResourceDiff

/** Unwraps a provisioner diff in tests, failing loudly if the diff returned an error. */
fun Result<ResourceDiff>.diffData(): ResourceDiff =
    when (this) {
        is Success<ResourceDiff> -> data
        is Error<ResourceDiff> -> throw AssertionError("expected diff to succeed but was error: $error")
    }

/**
 * Context for provisioners whose resources reference others (a server its volumes, a dns
 * record its zone): the referenced provisioners double as the lookup providers.
 */
fun hetznerTestContext(vararg lookupProviders: ResourceLookupProvider<*, *>) = TestProvisionerContext(lookupProviders.toList())

/** Context for provisioners under test that resolve no nested lookups. */
val TEST_PROVISIONER_CONTEXT = hetznerTestContext()
