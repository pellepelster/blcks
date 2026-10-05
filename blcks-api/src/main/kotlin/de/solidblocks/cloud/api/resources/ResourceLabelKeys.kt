package de.solidblocks.cloud.api.resources

object ResourceLabelKeys {
    const val NAMESPACE = "blcks.de"

    const val TENANT_NAME = "$NAMESPACE/tenant-name"

    const val TENANT_RESOURCE_ID = "$NAMESPACE/tenant-resource-id"

    const val ENVIRONMENT_NAME = "$NAMESPACE/environment-name"

    const val ENVIRONMENT_RESOURCE_ID = "$NAMESPACE/environment-resource-id"

    const val SERVICE_NAME = "$NAMESPACE/service-name"

    const val SERVICE_RESOURCE_ID = "$NAMESPACE/service-resource-id"

    const val DEPLOYMENT_RESOURCE_ID = "$NAMESPACE/deployment-resource-id"

    const val MAX_VALUE_LENGTH = 63

    fun labelValue(value: String) = value.take(MAX_VALUE_LENGTH).trimEnd('-', '.', '_')
}
