package de.solidblocks.cloud.model.resourcegroups

import de.solidblocks.cloud.model.entities.NamedResourceEntity
import de.solidblocks.cloud.model.entities.ResourceGroupId
import de.solidblocks.cloud.model.entities.ResourceGroupName
import de.solidblocks.cloud.model.entities.ResourceGroupResourceId
import de.solidblocks.cloud.model.tenants.TenantEntity

data class ResourceGroupEntity(
    override val id: ResourceGroupId,
    override val name: ResourceGroupName,
    override val resourceId: ResourceGroupResourceId,
    val tenant: TenantEntity,
) : NamedResourceEntity<ResourceGroupId, ResourceGroupResourceId, ResourceGroupName>
