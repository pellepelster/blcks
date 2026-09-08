package de.solidblocks.cloud.backend.deployment.model

import de.solidblocks.cloud.backend.deployment.DeploymentLogPage
import de.solidblocks.cloud.backend.deployment.LogLevel
import java.time.Instant

data class DeploymentLogPageResponse(
    val lines: List<DeploymentLogLineResponse>,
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
        lines =
            lines.map {
                DeploymentLogLineResponse(it.time, it.message, it.level, it.server, it.version)
            },
        total = total,
        page = page,
        pageSize = pageSize,
        windowStart = windowStart,
        windowEnd = windowEnd,
    )
