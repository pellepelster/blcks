package de.solidblocks.provisioner.aws.iam

import de.solidblocks.cloud.api.resources.BaseLabeledInfrastructureResourceRuntime

class AwsIamUserRuntime(
    val name: String,
    val arn: String,
    val inlinePolicy: String,
    labels: Map<String, String> = emptyMap(),
) : BaseLabeledInfrastructureResourceRuntime(labels) {
    override fun logText() = "IAM user '$name'"
}
