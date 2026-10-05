package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ProviderName
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.services.pages.PagesService
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.servertypes.DiskType
import de.solidblocks.cloud.model.servertypes.ServerTypeEntity
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentEntity
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentsRepository
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.core.secret.SecretService

fun createPage(
    serviceService: ServiceService,
    tenant: TenantEntity,
    name: String,
): ServiceEntity = serviceService.create(tenant.id, PagesService.TYPE, name, emptyMap(), tenant.permissions)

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

fun seedBackupRepository(
    secretService: SecretService,
    environment: EnvironmentId,
) {
    listOf(
        SecretType.EnvironmentAwsAccessKeyId to "AKIAEXAMPLE",
        SecretType.EnvironmentAwsSecretAccessKey to "bucket-writer-secret",
        SecretType.EnvironmentBackupEncryptionKey to "repository-passphrase",
    ).filter { (type, _) -> secretService.get(type, environment) == null }
        .forEach { (type, value) -> secretService.create(type, environment, value) }
}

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
