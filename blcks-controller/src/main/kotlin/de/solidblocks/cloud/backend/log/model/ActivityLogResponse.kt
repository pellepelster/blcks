package de.solidblocks.cloud.backend.log.model

import de.solidblocks.cloud.backend.model.NamedResourceReferenceResponse
import de.solidblocks.cloud.backend.model.toResponse
import de.solidblocks.cloud.model.log.ActivityLogEntity
import de.solidblocks.cloud.model.log.ActivityLogPage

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

fun ActivityLogPage.toResponse() =
    ActivityLogPageResponse(
        entries = entries.map { it.toResponse() },
        total = total,
        page = page,
        pageSize = pageSize,
    )

fun ActivityLogEntity.toResponse() =
    ActivityLogResponse(
        id = id.uuid.toString(),
        line = line,
        severity = severity.toString(),
        timestamp = timestamp.toString(),
        parent = parent?.uuid?.toString(),
        tenant = tenant?.toResponse(),
        resourceGroup = resourceGroup?.toResponse(),
        environment = environment?.toResponse(),
        service = service?.toResponse(),
        // the response shape is the same for all seven columns; a deployment has no name
        deployment =
            deployment?.let {
                NamedResourceReferenceResponse(id = it.id.uuid.toString(), resourceId = it.resourceId.id, name = null)
            },
        server = server?.toResponse(),
        domain = domain?.toResponse(),
        actor = actor?.uuid?.toString(),
    )
