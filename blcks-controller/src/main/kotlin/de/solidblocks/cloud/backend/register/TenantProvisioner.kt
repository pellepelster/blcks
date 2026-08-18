package de.solidblocks.cloud.backend.register

import de.solidblocks.cloud.backend.tenant.TenantService
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.cloud.model.entities.UserResourceId
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * The database half of a registration: the tenant and its first user, created together so a
 * failure leaves neither behind. [RegistrationService] compensates the Keycloak half around it.
 */
@Component
class TenantProvisioner(
    private val userService: UserService,
    private val tenantService: TenantService,
) {
    @Transactional
    fun provision(
        name: String,
        sub: String,
        tenantResourceId: TenantResourceId = TenantResourceId(newResourceId()),
        userResourceId: UserResourceId = UserResourceId(newResourceId()),
    ) {
        val tenant = tenantService.create(name, adminPermissions(), tenantResourceId)
        userService.addUser(name, sub, tenant.id, userResourceId)
    }
}
