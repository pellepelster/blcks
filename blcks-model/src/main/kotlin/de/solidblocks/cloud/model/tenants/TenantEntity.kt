package de.solidblocks.cloud.model.tenants

import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.NamedResourceEntity
import de.solidblocks.base.entities.NamedResourceEntityReference
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.model.db.tables.Tenants
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.status.HasEntityStatus
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity

data class TenantEntity(
    override val id: TenantId,
    override val name: TenantName,
    override val resourceId: TenantResourceId,
    val health: HealthEntity,
    val status: StatusEntity<TenantStatus>,
    val resourceGroups: List<NamedResourceEntityReference<ResourceGroupId, ResourceGroupResourceId, ResourceGroupName>>,
    val environments: List<NamedResourceEntityReference<EnvironmentId, EnvironmentResourceId, EnvironmentName>>,
) : NamedResourceEntity<TenantId, TenantResourceId, TenantName>,
    HasEntityStatus<TenantStatus> {
    override val statusType get() = TenantStatus::class

    fun toReference() = TenantEntityReference(this.id, this.resourceId, this.name)
}

class TenantEntityReference(
    id: TenantId,
    resourceId: TenantResourceId,
    name: TenantName,
) : NamedResourceEntityReference<TenantId, TenantResourceId, TenantName>(id, resourceId, name)

fun org.jooq.Record.toTenantEntityReference(tenants: Tenants = TENANTS): TenantEntityReference =
    TenantEntityReference(
        TenantId(get(tenants.ID)!!),
        TenantResourceId(get(tenants.RESOURCE_ID)!!),
        TenantName(get(tenants.NAME)!!),
    )
