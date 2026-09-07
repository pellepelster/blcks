package de.solidblocks.provisioner.aws.s3

import aws.sdk.kotlin.runtime.auth.credentials.StaticCredentialsProvider
import aws.sdk.kotlin.services.s3.S3Client
import aws.sdk.kotlin.services.s3.model.BucketAlreadyOwnedByYou
import aws.sdk.kotlin.services.s3.model.BucketLocationConstraint
import aws.sdk.kotlin.services.s3.model.CreateBucketConfiguration
import aws.sdk.kotlin.services.s3.model.CreateBucketRequest
import aws.sdk.kotlin.services.s3.model.Delete
import aws.sdk.kotlin.services.s3.model.DeleteBucketRequest
import aws.sdk.kotlin.services.s3.model.DeleteObjectsRequest
import aws.sdk.kotlin.services.s3.model.GetBucketTaggingRequest
import aws.sdk.kotlin.services.s3.model.HeadBucketRequest
import aws.sdk.kotlin.services.s3.model.ListObjectVersionsRequest
import aws.sdk.kotlin.services.s3.model.NoSuchBucket
import aws.sdk.kotlin.services.s3.model.NotFound
import aws.sdk.kotlin.services.s3.model.ObjectIdentifier
import aws.sdk.kotlin.services.s3.model.PublicAccessBlockConfiguration
import aws.sdk.kotlin.services.s3.model.PutBucketTaggingRequest
import aws.sdk.kotlin.services.s3.model.PutPublicAccessBlockRequest
import aws.sdk.kotlin.services.s3.model.S3Exception
import aws.sdk.kotlin.services.s3.model.Tag
import aws.sdk.kotlin.services.s3.model.Tagging
import de.solidblocks.cloud.api.DestroyableResourceProvisioner
import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.ProvisionerApplyContext
import de.solidblocks.cloud.api.ProvisionerDestroyContext
import de.solidblocks.cloud.api.ProvisionerDiffContext
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.ResourceProvisioner
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.has_changes
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.missing
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.up_to_date
import de.solidblocks.cloud.api.diff.createLabelDiff
import de.solidblocks.provisioner.aws.utils.DEFAULT_WAIT
import de.solidblocks.provisioner.aws.utils.WaitConfig
import de.solidblocks.provisioner.aws.utils.waitForAbsence
import de.solidblocks.provisioner.aws.utils.waitForConsecutive
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlin.reflect.KClass
import kotlin.time.Duration.Companion.seconds

/**
 * A bucket exists or it does not, and its tags are the one part the diff compares. The public
 * access block is applied on every run rather than compared, and the name is the identity in AWS
 * and cannot change.
 */
class AwsS3BucketProvisioner(
    private val accessKeyId: String,
    private val secretAccessKey: String,
    private val region: String,
    private val waitConfig: WaitConfig = DEFAULT_WAIT,
    private val lookupWaitConfig: WaitConfig = LOOKUP_WAIT,
) : ResourceLookupProvider<AwsS3BucketLookup, AwsS3BucketRuntime>,
    ResourceProvisioner<AwsS3Bucket, AwsS3BucketRuntime, AwsS3BucketLookup>,
    DestroyableResourceProvisioner<AwsS3BucketLookup> {
    private val logger = KotlinLogging.logger {}

    /**
     * Answers on the first hit, and reports nothing only after a run of misses.
     *
     * A bucket the account has just made can still answer 404, so a single miss reported an
     * environment's backup bucket lost moments after its own apply created it - see
     * [de.solidblocks.cloud.backend.environment.EnvironmentHealthCheckJob]. [apply] and [destroy]
     * count answers the same way. Only a miss pays the wait.
     */
    override suspend fun lookup(
        lookup: AwsS3BucketLookup,
        context: ProvisionerLookupContext,
    ) = lookupWaitConfig.waitForConsecutive(
        logWaitCallback = { logger.info { "waiting to confirm ${lookup.logText()} is not there" } },
    ) { lookupInternal(lookup) }

    suspend fun lookupInternal(lookup: AwsS3BucketLookup): AwsS3BucketRuntime? =
        s3Client().use { client ->
            if (!client.bucketExists(lookup.name)) {
                return null
            }

            AwsS3BucketRuntime(lookup.name, region, client.bucketTags(lookup.name))
        }

    /**
     * A bucket exists or it does not, and its tags are the one thing that can drift: the name is
     * the identity, and the public access block is applied on every run rather than compared.
     */
    override suspend fun diff(
        resource: AwsS3Bucket,
        context: ProvisionerDiffContext,
    ): Result<ResourceDiff> {
        val runtime = lookup(resource.asLookup(), context) ?: return Success(ResourceDiff(resource, missing))

        // A resource that declares no tags manages none, so the tags the bucket carries are
        // somebody else's and are not drift. The apply leaves them alone for the same reason.
        val changes = if (resource.labels.isEmpty()) emptyList() else createLabelDiff(resource, runtime)

        return Success(
            if (changes.isEmpty()) {
                ResourceDiff(resource, up_to_date)
            } else {
                ResourceDiff(resource, has_changes, changes = changes)
            },
        )
    }

    override suspend fun apply(
        resource: AwsS3Bucket,
        context: ProvisionerApplyContext,
    ): Result<AwsS3BucketRuntime> =
        s3Client().use { client ->
            if (!client.bucketExists(resource.name)) {
                logger.info { "creating ${resource.logText()} in region '$region'" }

                try {
                    client.createBucket(
                        CreateBucketRequest {
                            bucket = resource.name
                            // us-east-1 is the API's own default and is the one region it rejects
                            // as an explicit location constraint
                            if (region != US_EAST_1) {
                                createBucketConfiguration =
                                    CreateBucketConfiguration {
                                        locationConstraint = BucketLocationConstraint.fromValue(region)
                                    }
                            }
                        },
                    )
                } catch (e: BucketAlreadyOwnedByYou) {
                    // The head above said the bucket was not there, but a single miss is no proof:
                    // S3 takes an answer back moments after giving it. The bucket is this account's
                    // own and already exists, which is what this apply is after anyway.
                    logger.info { "${resource.logText()} already exists" }
                }

                waitConfig.waitForConsecutive(
                    CONSECUTIVE_ANSWERS,
                    { logger.info { "waiting for creation of ${resource.logText()}" } },
                ) {
                    runCatching { lookupInternal(resource.asLookup()) }.getOrNull()
                }
            }

            // Applied on every run, so a tag removed by hand comes back. The call replaces the
            // whole tag set, so a resource declaring tags declares all of them; one declaring none
            // leaves the bucket's tags alone.
            if (resource.labels.isNotEmpty()) {
                client.putBucketTagging(
                    PutBucketTaggingRequest {
                        bucket = resource.name
                        tagging =
                            Tagging {
                                tagSet =
                                    resource.labels.map {
                                        Tag {
                                            key = it.key
                                            value = it.value
                                        }
                                    }
                            }
                    },
                )
            }

            // Nothing this platform puts in a bucket is meant to be world readable, and a bucket
            // is created without the block, so it is applied on every run rather than only on the
            // run that created the bucket.
            client.putPublicAccessBlock(
                PutPublicAccessBlockRequest {
                    bucket = resource.name
                    publicAccessBlockConfiguration =
                        PublicAccessBlockConfiguration {
                            blockPublicAcls = true
                            blockPublicPolicy = true
                            restrictPublicBuckets = true
                            ignorePublicAcls = true
                        }
                },
            )

            // Waited for like the create above: S3 takes an answer back moments after giving it,
            // so one empty lookup would fail the apply of a bucket that is there.
            waitConfig
                .waitForConsecutive(
                    CONSECUTIVE_ANSWERS,
                    { logger.info { "waiting for ${resource.logText()}" } },
                ) {
                    runCatching { lookupInternal(resource.asLookup()) }.getOrNull()
                }?.let { Success(it) }
                ?: Error("error applying ${resource.logText()}")
        }

    /**
     * Empties the bucket before deleting it: AWS refuses to delete one holding anything, including
     * the delete markers and old versions a versioned bucket keeps out of sight.
     */
    override suspend fun destroy(
        lookup: AwsS3BucketLookup,
        context: ProvisionerDestroyContext,
    ): Boolean {
        s3Client().use { client ->
            // No head first: a single miss is no proof, and skipping the destroy on one would
            // leave a bucket behind. A bucket that is gone answers the listing with NoSuchBucket.
            try {
                var truncated = true
                while (truncated) {
                    val response = client.listObjectVersions(ListObjectVersionsRequest { bucket = lookup.name })
                    val toDelete =
                        (response.versions ?: emptyList()).map {
                            ObjectIdentifier {
                                key = it.key
                                versionId = it.versionId
                            }
                        } +
                            (response.deleteMarkers ?: emptyList()).map {
                                ObjectIdentifier {
                                    key = it.key
                                    versionId = it.versionId
                                }
                            }

                    if (toDelete.isNotEmpty()) {
                        client.deleteObjects(
                            DeleteObjectsRequest {
                                bucket = lookup.name
                                delete = Delete { objects = toDelete }
                            },
                        )
                    }
                    truncated = response.isTruncated == true
                }

                logger.info { "deleting ${lookup.logText()}" }
                client.deleteBucket(DeleteBucketRequest { bucket = lookup.name })
            } catch (e: NoSuchBucket) {
                return false
            } catch (e: S3Exception) {
                // the bucket went away between the check and here; only some operations model
                // that as NoSuchBucket, the others report it as a plain error code
                if (e.sdkErrorMetadata.errorCode != NO_SUCH_BUCKET) {
                    throw e
                }
                return false
            }
        }

        return waitConfig.waitForAbsence(
            CONSECUTIVE_ANSWERS,
            { logger.info { "waiting for deletion of ${lookup.logText()}" } },
        ) {
            // a lookup that failed says nothing about the bucket, so it counts as the bucket
            // still being there - an error passing for an absence would end the wait early
            runCatching { lookupInternal(lookup) }.getOrElse { AwsS3BucketRuntime(lookup.name, region) }
        }
    }

    /**
     * The bucket's tags, or an empty map when it carries none. A bucket without a tag set answers
     * `NoSuchTagSet` rather than an empty list.
     */
    private suspend fun S3Client.bucketTags(name: String) =
        try {
            getBucketTagging(GetBucketTaggingRequest { bucket = name })
                .tagSet
                .mapNotNull { tag -> tag.key?.let { key -> tag.value?.let { key to it } } }
                .toMap()
        } catch (e: S3Exception) {
            if (e.sdkErrorMetadata.errorCode != NO_SUCH_TAG_SET) {
                throw e
            }
            emptyMap()
        }

    private suspend fun S3Client.bucketExists(name: String) =
        try {
            headBucket(HeadBucketRequest { bucket = name })
            true
        } catch (e: NotFound) {
            false
        } catch (e: NoSuchBucket) {
            false
        }

    private fun s3Client() =
        S3Client {
            region = this@AwsS3BucketProvisioner.region
            credentialsProvider =
                StaticCredentialsProvider {
                    accessKeyId = this@AwsS3BucketProvisioner.accessKeyId
                    secretAccessKey = this@AwsS3BucketProvisioner.secretAccessKey
                }
        }

    override val supportedLookupType: KClass<*> = AwsS3BucketLookup::class

    override val supportedResourceType: KClass<*> = AwsS3Bucket::class

    companion object {
        private const val US_EAST_1 = "us-east-1"

        /** The error code S3 reports for a bucket that is not there. */
        private const val NO_SUCH_BUCKET = "NoSuchBucket"

        /** The error code S3 reports for a bucket that carries no tags at all. */
        private const val NO_SUCH_TAG_SET = "NoSuchTagSet"

        /**
         * S3 answers inconsistently for a bucket it has just created or deleted, so neither a
         * single hit nor a single miss is proof.
         */
        private const val CONSECUTIVE_ANSWERS = 5

        /**
         * What a lookup spends before it reports a bucket missing. Shorter than [DEFAULT_WAIT],
         * because a diff of a new environment waits this out on every run until the apply makes it.
         */
        private val LOOKUP_WAIT = WaitConfig(5, 2.seconds)
    }
}
