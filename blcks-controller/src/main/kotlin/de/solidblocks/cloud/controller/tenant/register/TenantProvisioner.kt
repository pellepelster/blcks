package de.solidblocks.cloud.controller.tenant.register

import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.base.entities.UserResourceId
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * The database half of a registration: the tenant and its first user, created together so a
 * failure leaves neither behind. [RegistrationService] compensates the Keycloak half around it.
 *
 * The entry for the user is written here and not in [UserService], which is the service that owns
 * the user: [ActivityLogService] resolves the acting user through [UserService], so a user service
 * that writes entries makes a cycle that the container cannot build. This is the only place that
 * makes a user row, so the entry is still written where the row is made (see ADR 0004).
 */
@Component
class TenantProvisioner(
    private val userService: UserService,
    private val tenantService: TenantService,
    private val activityLogService: ActivityLogService,
) {
    @Transactional
    fun provision(
        name: String,
        sub: String,
        tenantResourceId: TenantResourceId = TenantResourceId(newResourceId()),
        userResourceId: UserResourceId = UserResourceId(newResourceId()),
    ) {
        val tenant = tenantService.create(name, adminPermissions(), tenantResourceId)
        val user = userService.addUser(name, sub, tenant.id, userResourceId)

        // The name of a user is PII, so the entry names the user by its resource id. The entry
        // hangs off the tenant, which is the whole scope of a user (see `Entity.expand`).
        activityLogService.log(user, ActivityLogSeverity.info, "user created (${user.resourceId.id})")
    }
}
