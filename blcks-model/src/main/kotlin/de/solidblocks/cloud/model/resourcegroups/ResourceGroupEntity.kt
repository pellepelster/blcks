package de.solidblocks.cloud.model.resourcegroups

import de.solidblocks.base.entities.NamedResourceEntity
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.cloud.model.references.TenantEntityReference

data class ResourceGroupEntity(
    override val id: ResourceGroupId,
    override val name: ResourceGroupName,
    override val resourceId: ResourceGroupResourceId,
    val tenant: TenantEntityReference,
) : NamedResourceEntity<ResourceGroupId, ResourceGroupResourceId, ResourceGroupName> {
    override fun logText() = "resource group '${name.name}'"
}
