package de.solidblocks.core.tenant

import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId

data class TenantDeletionTarget(
    val id: TenantId,
    val resourceId: TenantResourceId,
    val name: TenantName,
)

interface TenantDeletionStep {
    val what: String

    val stage: Int

    fun requestDeletion(tenant: TenantDeletionTarget): Int

    fun isDeleted(tenant: TenantDeletionTarget): Boolean
}

object TenantDeletionStages {
    const val DEPLOYMENTS = 10
    const val SERVICES = 20
    const val SERVERS = 30
    const val DOMAINS = 40
    const val ENVIRONMENTS = 50
    const val KEYCLOAK = 60
    const val TENANT_STORAGE = 70
}
