package de.solidblocks.model.resourcegroups

import de.solidblocks.model.entities.NamedResourceEntity
import de.solidblocks.model.entities.ResourceGroupId
import de.solidblocks.model.entities.ResourceGroupName
import de.solidblocks.model.entities.ResourceGroupResourceId
import de.solidblocks.model.tenants.TenantEntity

data class ResourceGroupEntity(
    override val id: ResourceGroupId,
    override val name: ResourceGroupName,
    override val resourceId: ResourceGroupResourceId,
    val tenant: TenantEntity,
) : NamedResourceEntity<ResourceGroupId, ResourceGroupResourceId, ResourceGroupName>
