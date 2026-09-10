package de.solidblocks.cloud.backend.log

import de.solidblocks.base.entities.AnyEntityId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.cloud.backend.log.model.ActivityLogResponse
import de.solidblocks.cloud.backend.log.model.toResponse
import de.solidblocks.cloud.backend.model.PagedResponse
import de.solidblocks.cloud.backend.model.Paging
import de.solidblocks.cloud.backend.model.toPagedResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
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
    /** [page] is 0-based and [pageSize] is held to [Paging.MAX_PAGE_SIZE]; see [Paging]. */
    @Operation(operationId = "listTenantActivityLog")
    @GetMapping(value = ["/activity-log"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "A page of the tenant's activity log"),
        ApiResponse(responseCode = "400", description = "A page or page size out of range"),
    )
    fun listForTenant(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @Parameter(
            description = "The 0-based page to read; the first page when left out.",
            schema = Schema(type = "integer", format = "int32", minimum = "0", defaultValue = "0"),
        )
        @RequestParam(required = false) page: Int? = null,
        @Parameter(
            description = "How many entries the page holds; at most 200, and 50 when left out.",
            schema = Schema(type = "integer", format = "int32", minimum = "1", maximum = "200", defaultValue = "50"),
        )
        @RequestParam(required = false) pageSize: Int? = null,
        @RequestParam(required = false) since: Instant?,
    ): PagedResponse<ActivityLogResponse> =
        activityLogService
            .logs(
                permissions = principal.permissions(),
                id = principal.tenant,
                page = Paging.page(page),
                pageSize = Paging.pageSize(pageSize),
                since = since,
            ).toPagedResponse { it.toResponse() }

    /**
     * The log of one resource. [environment] narrows it to what happened in that environment,
     * which is what a reader of a service that runs in several asks for - the service's own lines
     * are then not in it, because they did not happen in an environment.
     */
    @Operation(operationId = "listActivityLog")
    @GetMapping(value = ["/activity-log/{entityId}"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "A page of the resource's activity log"),
        ApiResponse(responseCode = "400", description = "A page or page size out of range"),
    )
    fun list(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable entityId: UUID,
        @Parameter(
            description = "The 0-based page to read; the first page when left out.",
            schema = Schema(type = "integer", format = "int32", minimum = "0", defaultValue = "0"),
        )
        @RequestParam(required = false) page: Int? = null,
        @Parameter(
            description = "How many entries the page holds; at most 200, and 50 when left out.",
            schema = Schema(type = "integer", format = "int32", minimum = "1", maximum = "200", defaultValue = "50"),
        )
        @RequestParam(required = false) pageSize: Int? = null,
        @RequestParam(required = false) since: Instant?,
        @RequestParam(required = false) environment: UUID?,
    ): PagedResponse<ActivityLogResponse> =
        activityLogService
            .logs(
                permissions = principal.permissions(),
                id = AnyEntityId(entityId),
                page = Paging.page(page),
                pageSize = Paging.pageSize(pageSize),
                since = since,
                environment = environment?.let { EnvironmentId(it) },
            ).toPagedResponse { it.toResponse() }
}
