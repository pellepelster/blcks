package de.solidblocks.backend.service

import de.solidblocks.backend.resourcegroup.ResourceGroupService
import de.solidblocks.model.entities.ServiceId
import de.solidblocks.model.entities.TenantId
import de.solidblocks.model.resources.ResourcePermissions
import de.solidblocks.model.services.ServiceEntity
import de.solidblocks.model.services.ServicesRepository
import org.springframework.stereotype.Service

/** Owns the `Service` entity; the only code that talks to [ServicesRepository]. */
@Service
class ServiceService(
    private val servicesRepository: ServicesRepository,
    private val resourceGroupService: ResourceGroupService,
) {
    fun create(
        tenant: TenantId,
        name: String,
        permissions: ResourcePermissions,
    ): ServiceEntity {
        val resourceGroup =
            resourceGroupService.getDefault(tenant, permissions)
                ?: throw IllegalStateException("tenant ${tenant.uuid} has no default resource group")
        return servicesRepository.create(resourceGroup.id, name, DEFAULT_SERVICE_TYPE, permissions)
    }

    fun createFromWizard(
        tenant: TenantId,
        type: String,
        name: String,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ): ServiceEntity {
        val resourceGroup =
            resourceGroupService.getDefault(tenant, permissions)
                ?: throw IllegalStateException("tenant ${tenant.uuid} has no default resource group")
        return servicesRepository.create(resourceGroup.id, name, type, permissions, configuration)
    }

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ): List<ServiceEntity> = servicesRepository.list(tenant, permissions)

    fun get(
        id: ServiceId,
        permissions: ResourcePermissions,
    ): ServiceEntity? = servicesRepository.get(id, permissions)

    fun getConfiguration(
        id: ServiceId,
        permissions: ResourcePermissions,
    ): Map<String, Any>? = servicesRepository.getConfiguration(id, permissions)

    fun update(
        id: ServiceId,
        name: String,
        permissions: ResourcePermissions,
    ): ServiceEntity? = servicesRepository.update(id, name, permissions)

    fun update(
        id: ServiceId,
        name: String,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ): ServiceEntity? = servicesRepository.update(id, name, configuration, permissions)

    companion object {
        const val DEFAULT_SERVICE_TYPE = "docker"
    }
}
