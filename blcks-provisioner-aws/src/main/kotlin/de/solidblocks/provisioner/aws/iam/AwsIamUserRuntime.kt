package de.solidblocks.provisioner.aws.iam

import de.solidblocks.cloud.api.resources.BaseLabeledInfrastructureResourceRuntime

class AwsIamUserRuntime(
    val name: String,
    val arn: String,
    val inlinePolicy: String,
    /** The user's tags. Empty for a user that carries none. */
    labels: Map<String, String> = emptyMap(),
) : BaseLabeledInfrastructureResourceRuntime(labels) {
    override fun logText() = "IAM user '$name'"
}
