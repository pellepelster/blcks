package de.solidblocks.provisioner.aws.s3

import de.solidblocks.cloud.api.resources.BaseLabeledInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResource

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
    val arn = arn(name)

    override fun asLookup() = AwsS3BucketLookup(name)

    override fun logText() = "S3 bucket '$name'"

    override val lookupType = AwsS3BucketLookup::class

    companion object {
        fun arn(name: String) = "arn:aws:s3:::$name"
    }
}
