package de.solidblocks.cloud.backend.log

import de.solidblocks.base.entities.AnyEntityId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.cloud.backend.log.model.ActivityLogPageResponse
import de.solidblocks.cloud.backend.log.model.toResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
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

    /**
     * The log of one resource. [environment] narrows it to what happened in that environment,
     * which is what a reader of a service that runs in several asks for - the service's own lines
     * are then not in it, because they did not happen in an environment.
     */
    @Operation(operationId = "listActivityLog")
    @GetMapping(value = ["/activity-log/{entityId}"])
    fun list(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable entityId: UUID,
        @RequestParam(required = false) page: Int?,
        @RequestParam(required = false) pageSize: Int?,
        @RequestParam(required = false) since: Instant?,
        @RequestParam(required = false) environment: UUID?,
    ): ActivityLogPageResponse =
        activityLogService
            .logs(
                permissions = principal.permissions(),
                id = AnyEntityId(entityId),
                page = page ?: ActivityLogService.DEFAULT_PAGE,
                pageSize = pageSize ?: ActivityLogService.DEFAULT_PAGE_SIZE,
                since = since,
                environment = environment?.let { EnvironmentId(it) },
            ).toResponse()
}
