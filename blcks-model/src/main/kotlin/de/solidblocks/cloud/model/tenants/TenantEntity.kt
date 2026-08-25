package de.solidblocks.cloud.model.tenants

import de.solidblocks.base.entities.LogsAccountId
import de.solidblocks.base.entities.NamedResourceEntity
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.model.db.tables.Tenants
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ResourceGroupEntityReference
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.status.HasEntityStatus
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity

data class TenantEntity(
    override val id: TenantId,
    override val name: TenantName,
    override val resourceId: TenantResourceId,
    val logsAccountId: LogsAccountId,
    val health: HealthEntity,
    val status: StatusEntity<TenantStatus>,
    val resourceGroups: List<ResourceGroupEntityReference>,
    val environments: List<EnvironmentEntityReference>,
) : NamedResourceEntity<TenantId, TenantResourceId, TenantName>,
    HasEntityStatus<TenantStatus> {
    override val statusType get() = TenantStatus::class

    override fun logText() = "tenant '${name.name}'"

    fun toReference() = TenantEntityReference(this.id, this.resourceId, this.name, this.logsAccountId)
}

fun org.jooq.Record.toTenantEntityReference(tenants: Tenants = TENANTS): TenantEntityReference =
    TenantEntityReference(
        TenantId(get(tenants.ID)!!),
        TenantResourceId(get(tenants.RESOURCE_ID)!!),
        TenantName(get(tenants.NAME)!!),
        LogsAccountId(get(tenants.LOGS_ACCOUNT_ID)!!),
    )
