package de.solidblocks.cloud.backend.log

import de.solidblocks.base.entities.AnyEntityId
import de.solidblocks.cloud.backend.log.model.ActivityLogPageResponse
import de.solidblocks.cloud.backend.log.model.ActivityLogResponse
import de.solidblocks.cloud.backend.model.NamedResourceReferenceResponse
import de.solidblocks.cloud.backend.model.ResourceReferenceResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.model.log.ActivityLogEntity
import de.solidblocks.cloud.model.log.ActivityLogPage
import de.solidblocks.cloud.model.references.NamedResourceEntityReference
import de.solidblocks.cloud.model.references.ResourceEntityReference
import io.swagger.v3.oas.annotations.Operation
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.util.UUID

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class ActivityLogController(
    private val activityLogService: ActivityLogService,
) {
    @Operation(operationId = "listTenantActivityLog")
    @GetMapping(value = ["/activity-log"])
    fun listForTenant(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @RequestParam(required = false) page: Int?,
        @RequestParam(required = false) pageSize: Int?,
        @RequestParam(required = false) since: Instant?,
    ): ActivityLogPageResponse =
        activityLogService
            .logs(
                permissions = principal.permissions(),
                id = principal.tenant,
                page = page ?: ActivityLogService.DEFAULT_PAGE,
                pageSize = pageSize ?: ActivityLogService.DEFAULT_PAGE_SIZE,
                since = since,
            ).toResponse()

    @Operation(operationId = "listActivityLog")
    @GetMapping(value = ["/activity-log/{entityId}"])
    fun list(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable entityId: UUID,
        @RequestParam(required = false) page: Int?,
        @RequestParam(required = false) pageSize: Int?,
        @RequestParam(required = false) since: Instant?,
    ): ActivityLogPageResponse =
        activityLogService
            .logs(
                permissions = principal.permissions(),
                id = AnyEntityId(entityId),
                page = page ?: ActivityLogService.DEFAULT_PAGE,
                pageSize = pageSize ?: ActivityLogService.DEFAULT_PAGE_SIZE,
                since = since,
            ).toResponse()

    private fun ActivityLogPage.toResponse() =
        ActivityLogPageResponse(
            entries = entries.map { it.toResponse() },
            total = total,
            page = page,
            pageSize = pageSize,
        )

    private fun ActivityLogEntity.toResponse() =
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

    private fun NamedResourceEntityReference<*, *, *>.toResponse() =
        NamedResourceReferenceResponse(id = id.uuid.toString(), resourceId = resourceId.id, name = name.name)

    private fun ResourceEntityReference<*, *>.toResponse() = ResourceReferenceResponse(id = id.uuid.toString(), resourceId = resourceId.id)
}
