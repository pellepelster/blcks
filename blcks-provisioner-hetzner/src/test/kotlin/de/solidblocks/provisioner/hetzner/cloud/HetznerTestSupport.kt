package de.solidblocks.provisioner.hetzner.cloud

import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.TestProvisionerContext
import de.solidblocks.cloud.api.diff.ResourceDiff

fun Result<ResourceDiff>.diffData(): ResourceDiff =
    when (this) {
        is Success<ResourceDiff> -> data
        is Error<ResourceDiff> -> throw AssertionError("expected diff to succeed but was error: $error")
    }

fun hetznerTestContext(vararg lookupProviders: ResourceLookupProvider<*, *>) = TestProvisionerContext(lookupProviders.toList())

val TEST_PROVISIONER_CONTEXT = hetznerTestContext()
