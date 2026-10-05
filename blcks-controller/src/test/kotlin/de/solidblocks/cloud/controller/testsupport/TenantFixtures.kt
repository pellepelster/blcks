package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import java.util.UUID

fun provisionTenant(
    tenantProvisioner: TenantProvisioner,
    tenantService: TenantService,
    subject: String = UUID.randomUUID().toString(),
    name: String = randomName("tenant"),
): TenantEntity {
    tenantProvisioner.provision(name, subject)
    return checkNotNull(tenantService.getByName(TenantName(name), adminPermissions())) {
        "tenant '$name' is missing right after provisioning it"
    }
}

val TenantEntity.permissions: ResourcePermissions get() = ResourcePermissions.tenantPermissions(name)
