package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import java.util.UUID

/**
 * A tenant with everything provisioning gives it: the user, the default resource group and the
 * default environment. Goes through [TenantProvisioner] rather than the repository, so a test
 * starts from the same state registering leaves behind - without needing a keycloak, which only
 * the layer above the provisioner talks to.
 *
 * Pass [subject] when the test also mints a token: the jwt converter resolves the user by it.
 */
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

/** What a request of this tenant's own user is allowed to see. */
val TenantEntity.permissions: ResourcePermissions get() = ResourcePermissions.tenantPermissions(name)
