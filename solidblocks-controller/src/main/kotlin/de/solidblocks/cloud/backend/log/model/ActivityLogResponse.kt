package de.solidblocks.cloud.backend.log.model

import de.solidblocks.cloud.backend.model.ResourceReferenceResponse

data class ActivityLogPageResponse(
    val entries: List<ActivityLogResponse>,
    val total: Long,
    val page: Int,
    val pageSize: Int,
)

data class ActivityLogResponse(
    val id: String,
    val line: String,
    val severity: String,
    val timestamp: String,
    val tenant: ResourceReferenceResponse?,
    val resourceGroup: ResourceReferenceResponse?,
    val environment: ResourceReferenceResponse?,
    val service: ResourceReferenceResponse?,
    val deployment: ResourceReferenceResponse?,
    val server: ResourceReferenceResponse?,
    val actor: String?,
)
