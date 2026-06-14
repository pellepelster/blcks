package de.solidblocks.model.tenants

import de.solidblocks.model.entities.EnvironmentId
import de.solidblocks.model.entities.EnvironmentName
import de.solidblocks.model.entities.EnvironmentResourceId
import de.solidblocks.model.entities.NamedResourceEntity
import de.solidblocks.model.entities.NamedResourceEntityBreadcrumb
import de.solidblocks.model.entities.ResourceGroupId
import de.solidblocks.model.entities.ResourceGroupName
import de.solidblocks.model.entities.ResourceGroupResourceId
import de.solidblocks.model.entities.TenantId
import de.solidblocks.model.entities.TenantName
import de.solidblocks.model.entities.TenantResourceId
import de.solidblocks.model.status.HealthEntity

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
