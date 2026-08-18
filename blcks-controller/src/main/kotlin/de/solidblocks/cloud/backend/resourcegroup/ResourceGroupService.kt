package de.solidblocks.cloud.backend.resourcegroup

import de.solidblocks.cloud.backend.error.throwIfInvalid
import de.solidblocks.cloud.backend.validation.validateName
import de.solidblocks.cloud.model.ModelConstants.DEFAULT_RESOURCE_GROUP_NAME
import de.solidblocks.cloud.model.entities.ResourceGroupName
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupEntity
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.springframework.stereotype.Service

@Service
class ResourceGroupService(
    private val resourceGroupsRepository: ResourceGroupsRepository,
) {
    private fun validate(name: String) = validateName(name)

    fun create(
        tenant: TenantId,
        name: String,
        permissions: ResourcePermissions,
    ): ResourceGroupEntity {
        validate(name).throwIfInvalid()

        return resourceGroupsRepository.create(tenant, name, permissions)
    }

    fun getDefault(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ): ResourceGroupEntity? = resourceGroupsRepository.get(tenant, ResourceGroupName(DEFAULT_RESOURCE_GROUP_NAME), permissions)
}
