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
     * says how far the operation got.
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

    /**
     * [environment] narrows the log to one environment; see `ActivityLogsRepository.list`.
     *
     * [page] is 0-based and [pageSize] is held to [MAX_PAGE_SIZE], because both go to the query as
     * its offset and limit. A value out of range raises [IllegalArgumentException], which the
     * controller answers as 400.
     */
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

        /**
         * The most root entries one page holds. The shared bound: a root entry brings its whole
         * sub-entry tree with it, so a page is more rows than its size, and the deployment log
         * raises its own bound above this one rather than this one being lowered.
         */
        const val MAX_PAGE_SIZE = Paging.MAX_PAGE_SIZE
    }
}
