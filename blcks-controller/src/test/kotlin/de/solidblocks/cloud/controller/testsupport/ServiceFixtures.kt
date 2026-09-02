package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.base.entities.ProviderName
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.services.pages.PagesService
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servertypes.DiskType
import de.solidblocks.cloud.model.servertypes.ServerTypeEntity
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentEntity
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentsRepository
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.tenants.TenantEntity

/** A pages service of [tenant], created the way the api creates one. */
fun createPage(
    serviceService: ServiceService,
    tenant: TenantEntity,
    name: String,
): ServiceEntity = serviceService.create(tenant.id, PagesService.TYPE, name, emptyMap(), tenant.permissions)

/**
 * Deploys [page] into the tenant's default environment and returns the pair that deployment
 * created. A page's s3 credentials are minted per environment by its first deployment there, so a
 * page that was only created has none - this is what a test that needs them asks for.
 *
 * A page runs on shared infrastructure, so the deployment needs no server type.
 */
fun deployPage(
    deploymentService: DeploymentService,
    environmentService: EnvironmentService,
    serviceEnvironmentsRepository: ServiceEnvironmentsRepository,
    tenant: TenantEntity,
    page: ServiceEntity,
): ServiceEnvironmentEntity {
    val environment = environmentService.getDefault(tenant.id, adminPermissions())!!
    deploymentService.create(page.id, environment.id, null, tenant.permissions)
    return serviceEnvironmentsRepository.get(page.id, environment.id, adminPermissions())!!
}

/**
 * A server type on the libvirt provider, creating that provider on first use. Server types are
 * global rather than per tenant, so a test that runs after another one may find it already there.
 */
fun seedServerType(
    providerService: ProviderService,
    serverTypeService: ServerTypeService,
    name: String,
    cpus: Int = 2,
    memory: Long = 4096,
    diskSize: Long = 40,
): ServerTypeEntity {
    providerService.getByName(ProviderName(LIBVIRT), adminPermissions())
        ?: providerService.create(LIBVIRT, LIBVIRT, adminPermissions())

    return serverTypeService.create(name, LIBVIRT, cpus, memory, diskSize, DiskType.SSD.literal, adminPermissions())
}

private const val LIBVIRT = "libvirt"
