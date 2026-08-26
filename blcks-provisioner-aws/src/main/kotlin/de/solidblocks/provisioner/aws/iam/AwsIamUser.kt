package de.solidblocks.provisioner.aws.iam

import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResource

class AwsIamUser(
    name: String,
    val inlinePolicy: String,
    dependsOn: Set<BaseResource> = emptySet(),
) : BaseInfrastructureResource<AwsIamUserRuntime>(name, dependsOn) {
    val policyName = policyName(name)

    override fun asLookup() = AwsIamUserLookup(name)

    override fun logText() = "IAM user '$name'"

    override val lookupType = AwsIamUserLookup::class

    companion object {
        /** The user's one inline policy, named after the user - a lookup has only the name. */
        fun policyName(userName: String) = "$userName-policy"
    }
}
