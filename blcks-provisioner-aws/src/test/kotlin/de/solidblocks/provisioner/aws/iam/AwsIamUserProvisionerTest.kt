package de.solidblocks.provisioner.aws.iam

import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiffStatus
import de.solidblocks.infra.test.SolidblocksTest
import de.solidblocks.infra.test.SolidblocksTestContext
import de.solidblocks.provisioner.aws.CapturingAccessKeySink
import de.solidblocks.provisioner.aws.TEST_PROVISIONER_CONTEXT
import de.solidblocks.provisioner.aws.awsTestContext
import de.solidblocks.provisioner.aws.diffData
import de.solidblocks.provisioner.aws.testResourceName
import io.kotest.assertions.assertSoftly
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.maps.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldHaveLength
import io.kotest.matchers.types.shouldBeTypeOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(SolidblocksTest::class)
@Tag("integration")
class AwsIamUserProvisionerTest {
    private val bucketArn = "arn:aws:s3:::my-test-bucket"

    private fun readOnlyPolicy() =
        """
        {
          "Version": "2012-10-17",
          "Statement": [
            {
              "Effect": "Allow",
              "Action": ["s3:GetObject", "s3:ListBucket"],
              "Resource": ["$bucketArn", "$bucketArn/*"]
            }
          ]
        }
        """.trimIndent()

    @Test
    fun testFlow(context: SolidblocksTestContext) {
        val provisioner =
            AwsIamUserProvisioner(
                System.getenv("AWS_ACCESS_KEY_ID"),
                System.getenv("AWS_SECRET_ACCESS_KEY"),
            )

        val sink = CapturingAccessKeySink()
        val applyContext = awsTestContext(sink)

        // registered with the harness before it exists, so a failing assertion below still
        // leaves the user - and the live key on it - to be cleaned up
        val name = context.aws().trackIamUser(testResourceName())
        val readOnly = AwsIamUser(name, readOnlyPolicy())
        val readWrite = AwsIamUser(name, AwsIamPolicies.bucketWritePolicy(bucketArn))

        runBlocking {
            // before create
            provisioner.lookup(readOnly.asLookup(), TEST_PROVISIONER_CONTEXT) shouldBe null
            assertSoftly(provisioner.diff(readOnly, TEST_PROVISIONER_CONTEXT).diffData()) {
                it.status shouldBe ResourceDiffStatus.missing
                it.changes.shouldBeEmpty()
            }

            // a run with nowhere to put the key creates nothing at all
            provisioner.apply(readOnly, TEST_PROVISIONER_CONTEXT).shouldBeTypeOf<Error<AwsIamUserRuntime>>()
            provisioner.lookup(readOnly.asLookup(), TEST_PROVISIONER_CONTEXT) shouldBe null

            // create
            provisioner.apply(readOnly, applyContext).shouldBeTypeOf<Success<AwsIamUserRuntime>>()

            sink.keys shouldHaveSize 1
            assertSoftly(sink.keys.getValue(name)) {
                it.first shouldHaveLength 20
                it.second shouldHaveLength 40
            }

            assertSoftly(provisioner.lookup(readOnly.asLookup(), TEST_PROVISIONER_CONTEXT)) {
                it.shouldNotBeNull()
                it.name shouldBe name
                it.arn shouldBe "arn:aws:iam::${it.arn.split(":")[4]}:user/$name"
            }

            assertSoftly(provisioner.diff(readOnly, TEST_PROVISIONER_CONTEXT).diffData()) {
                it.status shouldBe ResourceDiffStatus.up_to_date
                it.changes.shouldBeEmpty()
            }

            // a changed policy is a change
            assertSoftly(provisioner.diff(readWrite, TEST_PROVISIONER_CONTEXT).diffData()) {
                it.status shouldBe ResourceDiffStatus.has_changes
                it.changes shouldHaveSize 1
                it.changes[0].name shouldBe "policy"
            }

            provisioner.apply(readWrite, applyContext).shouldBeTypeOf<Success<AwsIamUserRuntime>>()

            assertSoftly(provisioner.diff(readWrite, TEST_PROVISIONER_CONTEXT).diffData()) {
                it.status shouldBe ResourceDiffStatus.up_to_date
                it.changes.shouldBeEmpty()
            }

            // the user already existed, so the apply minted no second key
            sink.keys shouldHaveSize 1

            // whitespace in a policy is not a change
            val policyWithExtraWhitespace = readWrite.inlinePolicy.replace("\"s3:GetObject\"", "\"s3:GetObject\"   ")
            assertSoftly(provisioner.diff(AwsIamUser(name, policyWithExtraWhitespace), TEST_PROVISIONER_CONTEXT).diffData()) {
                it.status shouldBe ResourceDiffStatus.up_to_date
                it.changes.shouldBeEmpty()
            }

            // destroy
            provisioner.destroy(readWrite.asLookup(), TEST_PROVISIONER_CONTEXT) shouldBe true
            provisioner.lookup(readWrite.asLookup(), TEST_PROVISIONER_CONTEXT) shouldBe null

            // destroying a user that is already gone reports that it had nothing to do
            provisioner.destroy(readWrite.asLookup(), TEST_PROVISIONER_CONTEXT) shouldBe false
        }
    }
}
