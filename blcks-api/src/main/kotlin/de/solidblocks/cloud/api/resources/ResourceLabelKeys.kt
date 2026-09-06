package de.solidblocks.cloud.api.resources

/**
 * The keys a resource at a provider is labeled with, and the rule that makes a value.
 *
 * The name of a resource at a provider is made of resource ids only, so it tells a person
 * nothing. These labels carry what the name no longer does: the tenant, the environment, the
 * service and the deployment the resource belongs to, each as the name a person reads and as the
 * resource id blcks addresses it by. A label is an aid to whoever looks at the provider; the
 * identity of a resource stays its name.
 *
 * Which keys a resource carries follows the context it is made in, not the provider. An AWS tag
 * and a hetzner label are the same thing under two words, so both use these keys.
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
     * [value] as a provider takes it: at most [MAX_VALUE_LENGTH] characters, and never ending in
     * a separator.
     *
     * A name in the model may have 255 characters and may end in `.`, `-` or `_`
     * (`EntityNames.VALID_NAME`), while a hetzner label value may not - it must match
     * `[a-zA-Z0-9]([-_.a-zA-Z0-9]*[a-zA-Z0-9])?`. Cutting a value is safe in a way that cutting a
     * name would not be, because a label is read and not addressed: two resources whose labels
     * were cut to the same value are still told apart by their names.
     */
    fun labelValue(value: String) = value.take(MAX_VALUE_LENGTH).trimEnd('-', '.', '_')
}
