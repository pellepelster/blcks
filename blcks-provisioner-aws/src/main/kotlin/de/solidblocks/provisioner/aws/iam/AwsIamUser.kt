package de.solidblocks.provisioner.aws.iam

import de.solidblocks.cloud.api.resources.BaseLabeledInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResource

class AwsIamUser(
    name: String,
    val inlinePolicy: String,
    dependsOn: Set<BaseResource> = emptySet(),
    labels: Map<String, String> = emptyMap(),
) : BaseLabeledInfrastructureResource<AwsIamUserRuntime>(name, dependsOn, labels) {
    val policyName = name

    override fun asLookup() = AwsIamUserLookup(name)

    override fun logText() = "IAM user '$name'"

    override val lookupType = AwsIamUserLookup::class
}
