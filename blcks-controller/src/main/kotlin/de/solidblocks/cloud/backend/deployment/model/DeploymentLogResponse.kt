package de.solidblocks.cloud.backend.deployment.model

import de.solidblocks.cloud.backend.deployment.DeploymentLogPage
import de.solidblocks.cloud.backend.deployment.LogLevel
import java.time.Instant

/**
 * A page of a deployment's log.
 *
 * The one endpoint whose page carries more than the shared four fields
 * ([de.solidblocks.cloud.backend.model.PagedResponse]): a log grows while it is being read, so a
 * page is cut out of a window frozen at the first read rather than out of the whole log. The four
 * shared fields are named and typed the same here, so a reader pages it the same way.
 */
data class DeploymentLogPageResponse(
    val items: List<DeploymentLogLineResponse>,
    val total: Long,
    val page: Int,
    val pageSize: Int,
    val windowStart: Instant,
    /** Hand it back as `until` on the following pages, so they page through the same window. */
    val windowEnd: Instant,
)

data class DeploymentLogLineResponse(
    val time: Instant,
    val message: String,
    val level: LogLevel?,
    val server: String?,
    /**
     * The service configuration version the record's deployment rolled out; null when the
     * record names a deployment that is no longer there to ask.
     */
    val version: Int?,
)

fun DeploymentLogPage.toResponse() =
    DeploymentLogPageResponse(
        items =
            lines.map {
                DeploymentLogLineResponse(it.time, it.message, it.level, it.server, it.version)
            },
        total = total,
        page = page,
        pageSize = pageSize,
        windowStart = windowStart,
        windowEnd = windowEnd,
    )
