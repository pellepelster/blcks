package de.solidblocks.provisioner.aws.s3

import de.solidblocks.cloud.api.resources.BaseLabeledInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResource

/**
 * A bucket, and the tags it carries. AWS calls them tags and hetzner calls them labels; they are
 * the same thing, so both take the map `ResourceLabelKeys` renders.
 */
class AwsS3Bucket(
    name: String,
    val region: String,
    dependsOn: Set<BaseResource> = emptySet(),
    labels: Map<String, String> = emptyMap(),
    preventDestroy: Boolean = false,
) : BaseLabeledInfrastructureResource<AwsS3BucketRuntime>(
        name,
        dependsOn,
        labels,
        preventDestroy = preventDestroy,
    ) {
    /** How the bucket is named in an IAM policy; derived from the name, so it needs no lookup. */
    val arn = arn(name)

    override fun asLookup() = AwsS3BucketLookup(name)

    override fun logText() = "S3 bucket '$name'"

    override val lookupType = AwsS3BucketLookup::class

    companion object {
        fun arn(name: String) = "arn:aws:s3:::$name"
    }
}
