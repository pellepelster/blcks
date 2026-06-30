package de.solidblocks.cloud.backend.log.model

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

/** A wire-format reference to a resource; [name] is null for resources without a name (deployment, server). */
data class ResourceReferenceResponse(
    val id: String,
    val resourceId: String,
    val name: String?,
)
