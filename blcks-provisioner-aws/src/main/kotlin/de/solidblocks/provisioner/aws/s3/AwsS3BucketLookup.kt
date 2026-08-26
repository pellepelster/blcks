package de.solidblocks.provisioner.aws.s3

import de.solidblocks.cloud.api.resources.BaseResourceLookup

class AwsS3BucketLookup(
    name: String,
) : BaseResourceLookup<AwsS3BucketRuntime>(name, emptySet()) {
    override fun logText() = "S3 bucket '$name'"
}
