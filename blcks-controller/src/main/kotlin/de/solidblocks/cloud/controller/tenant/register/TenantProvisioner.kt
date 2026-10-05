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

        activityLogService.log(user, ActivityLogSeverity.info, "user created (${user.resourceId.id})")
    }
}
