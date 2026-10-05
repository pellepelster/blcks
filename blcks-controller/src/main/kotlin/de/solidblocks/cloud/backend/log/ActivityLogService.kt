package de.solidblocks.cloud.backend.log

import de.solidblocks.base.entities.ActivityLogId
import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.UserId
import de.solidblocks.cloud.backend.model.Paging
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.model.Page
import de.solidblocks.cloud.model.log.ActivityLogEntity
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.log.ActivityLogsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Service
import java.time.Instant

@Service
class ActivityLogService(
    private val activityLogsRepository: ActivityLogsRepository,
    private val userService: UserService,
) {
    fun log(
        entity: Entity<*>,
        severity: ActivityLogSeverity,
        message: String,
        parent: ActivityLogId? = null,
    ): ActivityLogId = activityLogsRepository.log(entity, severity, message, currentActor(), parent)

    fun <T> scope(
        entity: Entity<*>,
        message: String,
        parent: ActivityLogId? = null,
        block: (ActivityLogScope) -> T,
    ): T {
        val scope = ActivityLogScope(this, entity, log(entity, ActivityLogSeverity.info, message, parent))

        return try {
            block(scope)
        } catch (e: Exception) {
            scope.log(ActivityLogSeverity.error, e.message ?: e.javaClass.simpleName)
            throw e
        }
    }

    fun logs(
        permissions: ResourcePermissions,
        id: EntityId,
        page: Int = DEFAULT_PAGE,
        pageSize: Int = DEFAULT_PAGE_SIZE,
        since: Instant? = null,
        environment: EnvironmentId? = null,
    ): Page<ActivityLogEntity> {
        require(page >= 0) { "page must not be negative" }
        require(pageSize in 1..MAX_PAGE_SIZE) { "page size must be between 1 and $MAX_PAGE_SIZE" }

        return activityLogsRepository.list(permissions, id, page, pageSize, since, environment)
    }

    private fun currentActor(): UserId? {
        val authentication = SecurityContextHolder.getContext().authentication ?: return null
        val principal = authentication.principal as? SolidblocksJwtPrincipal ?: return null
        return userService.getBySub(principal.subject)?.id
    }

    companion object {
        const val DEFAULT_PAGE = Paging.DEFAULT_PAGE

        const val DEFAULT_PAGE_SIZE = Paging.DEFAULT_PAGE_SIZE

        const val MAX_PAGE_SIZE = Paging.MAX_PAGE_SIZE
    }
}
