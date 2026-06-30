package de.solidblocks.cloud.backend.log

import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.model.entities.ActivityLogId
import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.entities.UserId
import de.solidblocks.cloud.model.log.ActivityLogPage
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.log.ActivityLogsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Service
import java.time.Instant

/**
 * Owns the activity log; the only code that talks to [ActivityLogsRepository]. The acting
 * user is resolved from the current security context (via [UserService]) so callers need
 * not thread an actor through — background/seeder calls without a security context simply
 * record a null actor.
 */
@Service
class ActivityLogService(
    private val activityLogsRepository: ActivityLogsRepository,
    private val userService: UserService,
) {
    fun log(
        entity: Entity<*>,
        severity: ActivityLogSeverity,
        message: String,
    ): ActivityLogId = activityLogsRepository.log(entity, severity, message, currentActor()).id

    fun log(
        entity: Entity<*>,
        message: String,
        messageFailure: String,
        messageSuccess: String,
        block: () -> Boolean,
    ): Boolean {
        val actor = currentActor()
        activityLogsRepository.log(entity, ActivityLogSeverity.info, message, actor)

        val result = block.invoke()
        if (result) {
            activityLogsRepository.log(entity, ActivityLogSeverity.info, messageSuccess, actor)
        } else {
            activityLogsRepository.log(entity, ActivityLogSeverity.error, messageFailure, actor)
        }

        return result
    }

    fun logs(
        permissions: ResourcePermissions,
        id: EntityId,
        page: Int = DEFAULT_PAGE,
        pageSize: Int = DEFAULT_PAGE_SIZE,
        since: Instant? = null,
    ): ActivityLogPage = activityLogsRepository.list(permissions, id, page, pageSize, since)

    private fun currentActor(): UserId? {
        val authentication = SecurityContextHolder.getContext().authentication ?: return null
        val principal = authentication.principal as? SolidblocksJwtPrincipal ?: return null
        return userService.getBySub(principal.subject)?.id
    }

    companion object {
        const val DEFAULT_PAGE = 0
        const val DEFAULT_PAGE_SIZE = 50
    }
}
