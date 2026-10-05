package de.solidblocks.provisioner.aws.s3

import de.solidblocks.cloud.api.resources.BaseLabeledInfrastructureResourceRuntime

class AwsS3BucketRuntime(
    val name: String,
    val region: String,
    labels: Map<String, String> = emptyMap(),
) : BaseLabeledInfrastructureResourceRuntime(labels) {
    override fun logText() = "S3 bucket '$name'"
}
