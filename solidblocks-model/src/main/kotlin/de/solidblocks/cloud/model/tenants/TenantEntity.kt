package de.solidblocks.cloud.model.tenants

import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.EnvironmentName
import de.solidblocks.cloud.model.entities.EnvironmentResourceId
import de.solidblocks.cloud.model.entities.NamedResourceEntity
import de.solidblocks.cloud.model.entities.NamedResourceEntityReference
import de.solidblocks.cloud.model.entities.ResourceGroupId
import de.solidblocks.cloud.model.entities.ResourceGroupName
import de.solidblocks.cloud.model.entities.ResourceGroupResourceId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity

data class TenantEntity(
    override val id: TenantId,
    override val name: TenantName,
    override val resourceId: TenantResourceId,
    val health: HealthEntity,
    val status: StatusEntity,
    val resourceGroups: List<NamedResourceEntityReference<ResourceGroupId, ResourceGroupResourceId, ResourceGroupName>>,
    val environments: List<NamedResourceEntityReference<EnvironmentId, EnvironmentResourceId, EnvironmentName>>,
) : NamedResourceEntity<TenantId, TenantResourceId, TenantName> {
    fun toReference() = TenantEntityReference(this.id, this.resourceId, this.name)
}

class TenantEntityReference(
    id: TenantId,
    resourceId: TenantResourceId,
    name: TenantName,
) : NamedResourceEntityReference<TenantId, TenantResourceId, TenantName>(id, resourceId, name)
