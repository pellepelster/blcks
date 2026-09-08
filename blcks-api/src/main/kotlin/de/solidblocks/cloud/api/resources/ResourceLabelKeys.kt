package de.solidblocks.cloud.api.resources

/**
 * The keys a resource at a provider is labeled with, and the rule that makes a value.
 *
 * A resource is named from resource ids alone, so the name tells a person nothing. These labels
 * carry the tenant, environment, service and deployment instead, each as a readable name and as a
 * resource id. A label is an aid to whoever looks at the provider; the name stays the identity.
 *
 * Which keys a resource carries follows the context it is made in, not the provider, so an AWS tag
 * and a hetzner label use the same keys.
 */
object ResourceLabelKeys {
    /** Prefix of every key, so a label of blcks is told apart from one somebody else set. */
    const val NAMESPACE = "blcks.de"

    const val TENANT_NAME = "$NAMESPACE/tenant-name"

    const val TENANT_RESOURCE_ID = "$NAMESPACE/tenant-resource-id"

    const val ENVIRONMENT_NAME = "$NAMESPACE/environment-name"

    const val ENVIRONMENT_RESOURCE_ID = "$NAMESPACE/environment-resource-id"

    const val SERVICE_NAME = "$NAMESPACE/service-name"

    const val SERVICE_RESOURCE_ID = "$NAMESPACE/service-resource-id"

    const val DEPLOYMENT_RESOURCE_ID = "$NAMESPACE/deployment-resource-id"

    /**
     * Maximum length of a value. This is the hetzner limit, which is the lower of the two - an AWS
     * tag value may have 256 characters - so one rule renders a value for both providers.
     */
    const val MAX_VALUE_LENGTH = 63

    /**
     * [value] as a provider takes it: at most [MAX_VALUE_LENGTH] characters, never ending in a
     * separator.
     *
     * A model name may have 255 characters and end in `.`, `-` or `_` (`EntityNames.VALID_NAME`),
     * while a hetzner label value must match `[a-zA-Z0-9]([-_.a-zA-Z0-9]*[a-zA-Z0-9])?`. Cutting a
     * label is safe, because a label is read and not addressed.
     */
    fun labelValue(value: String) = value.take(MAX_VALUE_LENGTH).trimEnd('-', '.', '_')
}
