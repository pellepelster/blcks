package de.solidblocks.cloud.backend.log.model

import de.solidblocks.cloud.backend.model.NamedResourceReferenceResponse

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
    /** The entry this one hangs under; absent for a root entry. */
    val parent: String?,
    val tenant: NamedResourceReferenceResponse?,
    val resourceGroup: NamedResourceReferenceResponse?,
    val environment: NamedResourceReferenceResponse?,
    val service: NamedResourceReferenceResponse?,
    val deployment: NamedResourceReferenceResponse?,
    val server: NamedResourceReferenceResponse?,
    val domain: NamedResourceReferenceResponse?,
    val actor: String?,
)
