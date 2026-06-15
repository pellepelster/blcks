package de.solidblocks.backend.service

import de.solidblocks.backend.resourcegroup.ResourceGroupService
import de.solidblocks.backend.tenant.TenantService
import de.solidblocks.model.entities.ServiceId
import de.solidblocks.model.entities.TenantName
import de.solidblocks.model.resources.ResourcePermissions
import de.solidblocks.model.services.ServiceEntity
import de.solidblocks.model.services.ServicesRepository
import org.springframework.stereotype.Service

/** Owns the `Service` entity; the only code that talks to [ServicesRepository]. */
@Service
class ServiceService(
    private val servicesRepository: ServicesRepository,
    private val tenantService: TenantService,
    private val resourceGroupService: ResourceGroupService,
) {
    fun create(
        tenantName: TenantName,
        name: String,
        permissions: ResourcePermissions,
    ): ServiceEntity {
        val tenant = requireTenant(tenantName, permissions)
        val resourceGroup =
            resourceGroupService.getDefault(tenant.id, permissions)
                ?: throw IllegalStateException("tenant ${tenantName.name} has no default resource group")
        return servicesRepository.create(resourceGroup.id, name, DEFAULT_SERVICE_TYPE, permissions)
    }

    fun list(
        tenantName: TenantName,
        permissions: ResourcePermissions,
    ): List<ServiceEntity> = servicesRepository.list(requireTenant(tenantName, permissions).id, permissions)

    fun get(
        id: ServiceId,
        permissions: ResourcePermissions,
    ): ServiceEntity? = servicesRepository.get(id, permissions)

    private fun requireTenant(
        tenantName: TenantName,
        permissions: ResourcePermissions,
    ) = tenantService.getByName(tenantName, permissions)
        ?: throw IllegalStateException("tenant ${tenantName.name} not found")

    companion object {
        const val DEFAULT_SERVICE_TYPE = "docker"
    }
}
