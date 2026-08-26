package de.solidblocks.provisioner.aws.s3

import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResource

class AwsS3Bucket(
    name: String,
    val region: String,
    dependsOn: Set<BaseResource> = emptySet(),
) : BaseInfrastructureResource<AwsS3BucketRuntime>(name, dependsOn) {
    /** How the bucket is named in an IAM policy; derived from the name, so it needs no lookup. */
    val arn = arn(name)

    override fun asLookup() = AwsS3BucketLookup(name)

    override fun logText() = "S3 bucket '$name'"

    override val lookupType = AwsS3BucketLookup::class

    companion object {
        fun arn(name: String) = "arn:aws:s3:::$name"
    }
}
