package de.solidblocks.base

@Suppress("ktlint:standard:property-naming")
object BaseConstants {
    const val namespace: String = "blcks.de"

    const val managedByLabel: String = "$namespace/managed-by"

    const val instanceLabel: String = "$namespace/instance"

    const val tenantNameLabel: String = "$namespace/tenant-name"
    const val tenantResourceIdLabel: String = "$namespace/tenant-resource-id"

    const val userNameLabel: String = "$namespace/user-name"
    const val userResourceIdLabel: String = "$namespace/user-resource-id"

    const val resourceGroupNameLabel: String = "$namespace/resource-group-name"
    const val resourceGroupResourceIdLabel: String = "$namespace/resource-group-resource-id"

    const val environmentNameLabel: String = "$namespace/environment-name"
    const val environmentResourceIdLabel: String = "$namespace/environment-resource-id"

    const val serviceNameLabel: String = "$namespace/service-name"
    const val serviceResourceIdLabel: String = "$namespace/service-resource-id"

    const val deploymentResourceIdLabel: String = "$namespace/deployment-resource-id"

    const val componentLabel: String = "$namespace/component"

    const val versionLabel: String = "$namespace/version"

    const val deleteProtectionLabel: String = "$namespace/delete-protection"

    const val userDataLabel: String = "$namespace/static-user-data"

    const val sshKeysLabel: String = "$namespace/ssh-keys"
}
