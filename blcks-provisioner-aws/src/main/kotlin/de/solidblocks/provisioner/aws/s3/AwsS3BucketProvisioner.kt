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

    override suspend fun diff(
        resource: AwsS3Bucket,
        context: ProvisionerDiffContext,
    ): Result<ResourceDiff> {
        val runtime = lookup(resource.asLookup(), context) ?: return Success(ResourceDiff(resource, missing))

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
                            if (region != US_EAST_1) {
                                createBucketConfiguration =
                                    CreateBucketConfiguration {
                                        locationConstraint = BucketLocationConstraint.fromValue(region)
                                    }
                            }
                        },
                    )
                } catch (e: BucketAlreadyOwnedByYou) {
                    logger.info { "${resource.logText()} already exists" }
                }

                waitConfig.waitForConsecutive(
                    CONSECUTIVE_ANSWERS,
                    { logger.info { "waiting for creation of ${resource.logText()}" } },
                ) {
                    runCatching { lookupInternal(resource.asLookup()) }.getOrNull()
                }
            }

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

            waitConfig
                .waitForConsecutive(
                    CONSECUTIVE_ANSWERS,
                    { logger.info { "waiting for ${resource.logText()}" } },
                ) {
                    runCatching { lookupInternal(resource.asLookup()) }.getOrNull()
                }?.let { Success(it) }
                ?: Error("error applying ${resource.logText()}")
        }

    override suspend fun destroy(
        lookup: AwsS3BucketLookup,
        context: ProvisionerDestroyContext,
    ): Boolean {
        s3Client().use { client ->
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
            runCatching { lookupInternal(lookup) }.getOrElse { AwsS3BucketRuntime(lookup.name, region) }
        }
    }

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

        private const val NO_SUCH_BUCKET = "NoSuchBucket"

        private const val NO_SUCH_TAG_SET = "NoSuchTagSet"

        private const val CONSECUTIVE_ANSWERS = 5

        private val LOOKUP_WAIT = WaitConfig(5, 2.seconds)
    }
}
