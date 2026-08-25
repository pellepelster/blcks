package de.solidblocks.cloud.backend.deployment.model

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
    val priority: Int?,
    val unit: String?,
    val server: String?,
)
