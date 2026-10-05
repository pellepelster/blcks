package de.solidblocks.provisioner.aws

import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.TestProvisionerContext
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.provisioner.aws.iam.AwsAccessKeySink
import java.util.UUID

fun Result<ResourceDiff>.diffData(): ResourceDiff =
    when (this) {
        is Success<ResourceDiff> -> data
        is Error<ResourceDiff> -> throw AssertionError("expected diff to succeed but was error: $error")
    }

fun awsTestContext(vararg attributes: Any) = TestProvisionerContext(emptyList(), attributes.toList())

val TEST_PROVISIONER_CONTEXT = awsTestContext()

class CapturingAccessKeySink : AwsAccessKeySink {
    val keys = mutableMapOf<String, Pair<String, String>>()

    override fun store(
        userName: String,
        accessKeyId: String,
        secretAccessKey: String,
    ) {
        keys[userName] = accessKeyId to secretAccessKey
    }
}

fun testResourceName() = "test-${UUID.randomUUID().toString().lowercase().take(16)}"
