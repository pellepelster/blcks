package de.solidblocks.provisioner.aws

import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.TestProvisionerContext
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.provisioner.aws.iam.AwsAccessKeySink
import java.util.UUID

/** Unwraps a provisioner diff in tests, failing loudly if the diff returned an error. */
fun Result<ResourceDiff>.diffData(): ResourceDiff =
    when (this) {
        is Success<ResourceDiff> -> data
        is Error<ResourceDiff> -> throw AssertionError("expected diff to succeed but was error: $error")
    }

/**
 * Context for the provisioners under test. They resolve no nested lookups, so it carries no
 * lookup providers - only what the run hands them, an access key sink among it.
 */
fun awsTestContext(vararg attributes: Any) = TestProvisionerContext(emptyList(), attributes.toList())

val TEST_PROVISIONER_CONTEXT = awsTestContext()

/** Stands in for the controller's secret store, so a test can read what the run stored. */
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

/**
 * A name no other run of this test uses. Bucket names are unique across all of AWS and an IAM
 * user name across the account, so a fixed name would collide with a run that is still cleaning
 * up - and both are limited in length and to lowercase.
 */
fun testResourceName() = "test-${UUID.randomUUID().toString().lowercase().take(16)}"
