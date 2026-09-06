package de.solidblocks.provisioner.aws.iam

import de.solidblocks.cloud.api.resources.BaseLabeledInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResource

/**
 * An IAM user with one inline policy, and the tags it carries. AWS calls them tags and hetzner
 * calls them labels; they are the same thing, so both take the map `ResourceLabelKeys` renders.
 */
class AwsIamUser(
    name: String,
    val inlinePolicy: String,
    dependsOn: Set<BaseResource> = emptySet(),
    labels: Map<String, String> = emptyMap(),
) : BaseLabeledInfrastructureResource<AwsIamUserRuntime>(name, dependsOn, labels) {
    /**
     * The user's one inline policy. It carries the name of the user, because an inline policy is
     * a document under its user rather than an object of its own: the pair is unique already, and
     * a suffix would only be a second name to keep.
     *
     * An inline policy cannot be tagged. It is reached through its user, so it is covered by the
     * tags of the user.
     */
    val policyName = name

    override fun asLookup() = AwsIamUserLookup(name)

    override fun logText() = "IAM user '$name'"

    override val lookupType = AwsIamUserLookup::class
}
