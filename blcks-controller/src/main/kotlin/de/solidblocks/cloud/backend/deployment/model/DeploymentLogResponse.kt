package de.solidblocks.cloud.backend.deployment.model

import de.solidblocks.cloud.backend.deployment.DeploymentLogPage
import de.solidblocks.cloud.backend.deployment.LogLevel
import java.time.Instant

data class DeploymentLogPageResponse(
    val items: List<DeploymentLogLineResponse>,
    val total: Long,
    val page: Int,
    val pageSize: Int,
    val windowStart: Instant,
    val windowEnd: Instant,
)

data class DeploymentLogLineResponse(
    val time: Instant,
    val message: String,
    val level: LogLevel?,
    val server: String?,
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
