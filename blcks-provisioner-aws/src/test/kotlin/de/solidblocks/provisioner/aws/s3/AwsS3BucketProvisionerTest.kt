package de.solidblocks.provisioner.aws.s3

import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiffStatus
import de.solidblocks.infra.test.SolidblocksTest
import de.solidblocks.infra.test.SolidblocksTestContext
import de.solidblocks.provisioner.aws.TEST_PROVISIONER_CONTEXT
import de.solidblocks.provisioner.aws.diffData
import de.solidblocks.provisioner.aws.testResourceName
import de.solidblocks.provisioner.aws.utils.DEFAULT_WAIT
import de.solidblocks.provisioner.aws.utils.waitForConsecutive
import io.kotest.assertions.assertSoftly
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeTypeOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(SolidblocksTest::class)
@Tag("integration")
class AwsS3BucketProvisionerTest {
    @Test
    fun testFlow(context: SolidblocksTestContext) {
        val region = System.getenv("AWS_REGION")
        val provisioner =
            AwsS3BucketProvisioner(
                System.getenv("AWS_ACCESS_KEY_ID"),
                System.getenv("AWS_SECRET_ACCESS_KEY"),
                region,
            )

        // registered with the harness before it exists, so a failing assertion below still
        // leaves the bucket to be cleaned up rather than to be paid for
        val name = context.aws().trackBucket(testResourceName())
        val resource = AwsS3Bucket(name, region, labels = LABELS)

        runBlocking {
            // before create
            provisioner.lookup(resource.asLookup(), TEST_PROVISIONER_CONTEXT) shouldBe null
            assertSoftly(provisioner.diff(resource, TEST_PROVISIONER_CONTEXT).diffData()) {
                it.status shouldBe ResourceDiffStatus.missing
                it.changes.shouldBeEmpty()
            }

            // create
            provisioner
                .apply(resource, TEST_PROVISIONER_CONTEXT)
                .shouldBeTypeOf<Success<AwsS3BucketRuntime>>()

            eventually {
                assertSoftly(provisioner.lookup(resource.asLookup(), TEST_PROVISIONER_CONTEXT)) {
                    it.shouldNotBeNull()
                    it.name shouldBe name
                    it.region shouldBe region
                }

                assertSoftly(provisioner.diff(resource, TEST_PROVISIONER_CONTEXT).diffData()) {
                    it.status shouldBe ResourceDiffStatus.up_to_date
                    it.changes.shouldBeEmpty()
                }
            }

            // applying the existing bucket again changes nothing about it
            provisioner
                .apply(resource, TEST_PROVISIONER_CONTEXT)
                .shouldBeTypeOf<Success<AwsS3BucketRuntime>>()
            eventually {
                provisioner.diff(resource, TEST_PROVISIONER_CONTEXT).diffData().status shouldBe ResourceDiffStatus.up_to_date
            }

            // the tags the bucket was applied with are read back as they were written
            eventually {
                provisioner.lookup(resource.asLookup(), TEST_PROVISIONER_CONTEXT)?.labels shouldBe LABELS
            }

            // a tag that is taken out of the declaration is taken off the bucket, and the diff
            // says so before the apply does it
            val fewerLabels = AwsS3Bucket(name, region, labels = LABELS - EXTRA_LABEL_KEY)
            eventually {
                assertSoftly(provisioner.diff(fewerLabels, TEST_PROVISIONER_CONTEXT).diffData()) {
                    it.status shouldBe ResourceDiffStatus.has_changes
                    it.changes.map { change -> change.name } shouldBe listOf("label '$EXTRA_LABEL_KEY'")
                }
            }

            provisioner
                .apply(fewerLabels, TEST_PROVISIONER_CONTEXT)
                .shouldBeTypeOf<Success<AwsS3BucketRuntime>>()
            eventually {
                provisioner.lookup(fewerLabels.asLookup(), TEST_PROVISIONER_CONTEXT)?.labels shouldBe fewerLabels.labels
                provisioner.diff(fewerLabels, TEST_PROVISIONER_CONTEXT).diffData().status shouldBe ResourceDiffStatus.up_to_date
            }

            // destroy
            provisioner.destroy(resource.asLookup(), TEST_PROVISIONER_CONTEXT) shouldBe true

            eventually {
                provisioner.lookup(resource.asLookup(), TEST_PROVISIONER_CONTEXT) shouldBe null
            }

            // destroying a bucket that is already gone reports that it had nothing to do
            provisioner.destroy(resource.asLookup(), TEST_PROVISIONER_CONTEXT) shouldBe false
        }
    }

    companion object {
        /** The key the test takes back out of the declaration to see the tag removed again. */
        private const val EXTRA_LABEL_KEY = "blcks.de/environment-name"

        private val LABELS =
            mapOf(
                "blcks.de/tenant-name" to "acme",
                EXTRA_LABEL_KEY to "default",
            )
    }

    /**
     * Retries [block] until it holds. S3 answers for a bucket it has only just created or deleted
     * inconsistently - it takes an answer back moments after giving it - so an assertion that reads
     * it once fails on a bucket that is in every way correct. The last attempt runs outside the
     * retry so a failure surfaces as the assertion error it is, not as a timeout.
     */
    private suspend fun eventually(block: suspend () -> Unit) {
        DEFAULT_WAIT.waitForConsecutive { runCatching { block() }.getOrNull() } ?: block()
    }
}
