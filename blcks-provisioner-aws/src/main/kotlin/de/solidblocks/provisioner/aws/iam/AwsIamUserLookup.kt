package de.solidblocks.provisioner.aws.iam

import de.solidblocks.cloud.api.resources.BaseResourceLookup

class AwsIamUserLookup(
    name: String,
) : BaseResourceLookup<AwsIamUserRuntime>(name, emptySet()) {
    override fun logText() = "IAM user '$name'"
}
