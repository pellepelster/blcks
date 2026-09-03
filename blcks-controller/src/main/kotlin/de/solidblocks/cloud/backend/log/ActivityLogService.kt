package de.solidblocks.cloud.backend.log

import de.solidblocks.base.entities.ActivityLogId
import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.UserId
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.model.log.ActivityLogPage
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.log.ActivityLogsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Service
import java.time.Instant

/**
 * The acting user is resolved from the current security context (via [UserService]) so callers need
 * not thread an actor through - background/seeder calls without a security context record a null actor.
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
        parent: ActivityLogId? = null,
    ): ActivityLogId = activityLogsRepository.log(entity, severity, message, currentActor(), parent)

    /**
     * Records [message] and runs [block] with a scope whose entries hang under it, so a multi-step
     * operation reads as one tree:
     *
     * ```
     * creating server
     *   creating disk
     *   attaching disk
     * ```
     *
     * A failing block is recorded as an error sub-entry and the exception rethrown, so the tree
     * shows how far the operation got.
     */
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

    fun log(
        entity: Entity<*>,
        message: String,
        messageFailure: String,
        messageSuccess: String,
        block: () -> Boolean,
    ): Boolean =
        scope(entity, message) { scope ->
            val result = block.invoke()
            if (result) {
                scope.log(ActivityLogSeverity.info, messageSuccess)
            } else {
                scope.log(ActivityLogSeverity.error, messageFailure)
            }

            result
        }

    /** [environment] narrows the log to one environment; see `ActivityLogsRepository.list`. */
    fun logs(
        permissions: ResourcePermissions,
        id: EntityId,
        page: Int = DEFAULT_PAGE,
        pageSize: Int = DEFAULT_PAGE_SIZE,
        since: Instant? = null,
        environment: EnvironmentId? = null,
    ): ActivityLogPage = activityLogsRepository.list(permissions, id, page, pageSize, since, environment)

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
