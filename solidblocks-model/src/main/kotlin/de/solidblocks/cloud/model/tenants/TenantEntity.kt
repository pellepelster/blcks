package de.solidblocks.cloud.model.tenants

import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.EnvironmentName
import de.solidblocks.cloud.model.entities.EnvironmentResourceId
import de.solidblocks.cloud.model.entities.NamedResourceEntity
import de.solidblocks.cloud.model.entities.NamedResourceEntityBreadcrumb
import de.solidblocks.cloud.model.entities.ResourceGroupId
import de.solidblocks.cloud.model.entities.ResourceGroupName
import de.solidblocks.cloud.model.entities.ResourceGroupResourceId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.cloud.model.status.HealthEntity

data class TenantEntity(
    override val id: TenantId,
    override val name: TenantName,
    override val resourceId: TenantResourceId,
    val health: HealthEntity,
    val resourceGroups: List<NamedResourceEntityBreadcrumb<ResourceGroupId, ResourceGroupResourceId, ResourceGroupName>>,
    val environments: List<NamedResourceEntityBreadcrumb<EnvironmentId, EnvironmentResourceId, EnvironmentName>>,
) : NamedResourceEntity<TenantId, TenantResourceId, TenantName>

class TenantEntityBreadcrumb(
    id: TenantId,
    resourceId: TenantResourceId,
    name: TenantName,
) : NamedResourceEntityBreadcrumb<TenantId, TenantResourceId, TenantName>(id, resourceId, name)

fun TenantEntity.toTenantBreadcrumb() = TenantEntityBreadcrumb(id, resourceId, name)
