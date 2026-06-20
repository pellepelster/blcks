package de.solidblocks.cloud.backend.resourcegroup

import de.solidblocks.cloud.model.entities.ResourceGroupName
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupEntity
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.springframework.stereotype.Service

/** Owns the `ResourceGroup` entity; the only code that talks to [ResourceGroupsRepository]. */
@Service
class ResourceGroupService(
    private val resourceGroupsRepository: ResourceGroupsRepository,
) {
    fun create(
        tenant: TenantId,
        name: String,
        permissions: ResourcePermissions,
    ): ResourceGroupEntity = resourceGroupsRepository.create(tenant, name, permissions)

    /** The tenant's default resource group, created during tenant provisioning. */
    fun getDefault(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ): ResourceGroupEntity? = resourceGroupsRepository.get(tenant, ResourceGroupName(DEFAULT_RESOURCE_GROUP_NAME), permissions)

    companion object {
        const val DEFAULT_RESOURCE_GROUP_NAME = "default"
    }
}
