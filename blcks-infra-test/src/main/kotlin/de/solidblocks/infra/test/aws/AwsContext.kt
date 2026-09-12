package de.solidblocks.infra.test.aws

import com.amazonaws.SdkClientException
import com.amazonaws.services.identitymanagement.AmazonIdentityManagementClientBuilder
import com.amazonaws.services.identitymanagement.model.DeleteAccessKeyRequest
import com.amazonaws.services.identitymanagement.model.DeleteUserPolicyRequest
import com.amazonaws.services.identitymanagement.model.DeleteUserRequest
import com.amazonaws.services.identitymanagement.model.ListAccessKeysRequest
import com.amazonaws.services.identitymanagement.model.ListUserPoliciesRequest
import com.amazonaws.services.identitymanagement.model.NoSuchEntityException
import com.amazonaws.services.s3.AmazonS3ClientBuilder
import com.amazonaws.services.s3.model.AmazonS3Exception
import com.amazonaws.services.s3.model.BucketTaggingConfiguration
import com.amazonaws.services.s3.model.SetBucketTaggingConfigurationRequest
import com.amazonaws.services.s3.model.TagSet
import de.solidblocks.infra.test.TestContext
import de.solidblocks.infra.test.output.logInfo
import de.solidblocks.infra.test.output.logWarning
import de.solidblocks.infra.test.testLabels
import java.net.UnknownHostException

fun awsTestContext(testId: String? = null) = AwsTestContext(testId)

class AwsTestContext(
    testId: String? = null,
) : TestContext(testId) {
    private val s3 = AmazonS3ClientBuilder.defaultClient()

    // IAM is a global service, so its client is built for the region the sdk names for it
    private val iam = AmazonIdentityManagementClientBuilder.defaultClient()

    val defaultLabels = testLabels(this.testId)

    val buckets = mutableListOf<String>()

    val iamUsers = mutableListOf<String>()

    init {
        logInfo(
            "created AWS test context, all created resources will be labeled with ${
                defaultLabels.entries.joinToString(", ") {
                    "${it.key}=${it.value}"
                }
            }",
        )

        logWarning(
            "after test completion, alls resources with the labels ${
                defaultLabels.entries.joinToString(", ") {
                    "${it.key}=${it.value}"
                }
            } will be removed",
        )
    }

    private fun hasDefaultTags(bucketName: String): Boolean {
        val taggingConfig = s3.getBucketTaggingConfiguration(bucketName) ?: return false

        for (tagSet in taggingConfig.allTagSets) {
            if (defaultLabels.all { tagSet.allTags[it.key] == it.value }) {
                return true
            }
        }

        return false
    }

    /**
     * Registers a bucket this context did not create itself - what a test driving the bucket
     * provisioner has - so a run that fails before its own cleanup still leaves nothing behind.
     */
    fun trackBucket(name: String) = name.also { buckets.add(it) }

    /** The same for an IAM user, which a failed test would otherwise leave with a live key. */
    fun trackIamUser(name: String) = name.also { iamUsers.add(it) }

    /**
     * The names of the buckets of the account that start with [prefix]. For a caller that knows
     * how the resources it made are named, but not how many of them there are.
     */
    fun bucketNames(prefix: String): List<String> = s3.listBuckets().map { it.name }.filter { it.startsWith(prefix) }

    override fun afterAll() {
        buckets.forEach { clean(it) }
        iamUsers.forEach { cleanIamUser(it) }
    /*
    s3.listBuckets().stream().filter { bucket ->
        hasDefaultTags(bucket.name)
    }.forEach {
        logInfo(it.name)
    }*/
    }

    /**
     * Deletes a user the way IAM demands it: its policies and keys first, the user last. Best
     * effort - this runs after a test that may have deleted the user itself.
     */
    private fun cleanIamUser(user: String) {
        logInfo("deleting IAM user '$user'")

        try {
            iam.listUserPolicies(ListUserPoliciesRequest().withUserName(user)).policyNames.forEach {
                iam.deleteUserPolicy(DeleteUserPolicyRequest().withUserName(user).withPolicyName(it))
            }
            iam.listAccessKeys(ListAccessKeysRequest().withUserName(user)).accessKeyMetadata.forEach {
                iam.deleteAccessKey(DeleteAccessKeyRequest().withUserName(user).withAccessKeyId(it.accessKeyId))
            }
            iam.deleteUser(DeleteUserRequest().withUserName(user))
        } catch (e: NoSuchEntityException) {
            logInfo("IAM user '$user' is already gone")
        }
    }

    /**
     * Deletes [bucket] with whatever is still in it, or reports it gone.
     *
     * Best effort, like [cleanIamUser]: the test or its subject may have deleted the bucket
     * already. A bucket that is gone has no virtual host, and the sdk answers the existence check
     * with an [UnknownHostException] rather than a 404, which is read as the same answer.
     */
    fun clean(bucket: String) {
        logInfo("deleting S3 bucket '$bucket'")

        val exists =
            try {
                s3.doesBucketExistV2(bucket)
            } catch (e: SdkClientException) {
                if (e.cause !is UnknownHostException) throw e
                logInfo("S3 bucket '$bucket' is already gone")
                false
            }

        if (exists) {
            emptyBucket(bucket)

            try {
                s3.deleteBucket(bucket)
            } catch (e: AmazonS3Exception) {
                if (e.errorCode == "BucketNotEmpty") {
                    emptyBucket(bucket)
                }
                s3.deleteBucket(bucket)
            }
        }
    }

    private fun emptyBucket(bucket: String) {
        var objectListing = s3.listObjects(bucket)

        while (true) {
            for (objectSummary in objectListing.objectSummaries) {
                s3.deleteObject(bucket, objectSummary.getKey())
            }

            if (objectListing.isTruncated) {
                objectListing = s3.listNextBatchOfObjects(objectListing)
            } else {
                break
            }
        }
    }

    fun createBucket(name: String? = null): String {
        val bucket = name ?: "test-${this.testId.lowercase()}"

        if (!s3.doesBucketExistV2(bucket)) {
            logInfo("creating S3 bucket '$bucket'")
            s3.createBucket(bucket)
            buckets.add(bucket)
            s3.setBucketTaggingConfiguration(
                SetBucketTaggingConfigurationRequest(
                    bucket,
                    BucketTaggingConfiguration()
                        .withTagSets(
                            TagSet(defaultLabels),
                        ),
                ),
            )
        }

        while (!s3.doesBucketExistV2(bucket)) {
            logInfo("waiting for S3 bucket '$bucket'")
            Thread.sleep(1000)
        }

        return bucket
    }
}
