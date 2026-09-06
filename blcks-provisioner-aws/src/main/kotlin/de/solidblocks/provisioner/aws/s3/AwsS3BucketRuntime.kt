package de.solidblocks.provisioner.aws.s3

import de.solidblocks.cloud.api.resources.BaseLabeledInfrastructureResourceRuntime

class AwsS3BucketRuntime(
    val name: String,
    val region: String,
    /** The bucket's tags. Empty for a bucket that carries no tag set at all. */
    labels: Map<String, String> = emptyMap(),
) : BaseLabeledInfrastructureResourceRuntime(labels) {
    override fun logText() = "S3 bucket '$name'"
}
