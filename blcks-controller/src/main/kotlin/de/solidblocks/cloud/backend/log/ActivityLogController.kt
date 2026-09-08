package de.solidblocks.cloud.backend.log

import de.solidblocks.base.entities.AnyEntityId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.cloud.backend.log.model.ActivityLogPageResponse
import de.solidblocks.cloud.backend.log.model.toResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.time.Instant
import java.util.UUID

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class ActivityLogController(
    private val activityLogService: ActivityLogService,
) {
    /** [page] is 0-based and [pageSize] is held to [ActivityLogService.MAX_PAGE_SIZE]. */
    @Operation(operationId = "listTenantActivityLog")
    @GetMapping(value = ["/activity-log"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "A page of the tenant's activity log"),
        ApiResponse(responseCode = "400", description = "A page out of range"),
    )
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
                page = checkedPage(page),
                pageSize = checkedPageSize(pageSize),
                since = since,
            ).toResponse()

    /**
     * The log of one resource. [environment] narrows it to what happened in that environment,
     * which is what a reader of a service that runs in several asks for - the service's own lines
     * are then not in it, because they did not happen in an environment.
     */
    @Operation(operationId = "listActivityLog")
    @GetMapping(value = ["/activity-log/{entityId}"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "A page of the resource's activity log"),
        ApiResponse(responseCode = "400", description = "A page out of range"),
    )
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
                page = checkedPage(page),
                pageSize = checkedPageSize(pageSize),
                since = since,
                environment = environment?.let { EnvironmentId(it) },
            ).toResponse()

    /**
     * Page and page size reach the query as its offset and its limit, so they are refused here
     * rather than handed on: a negative page is a broken query, and an unbounded page size is an
     * unbounded read.
     */
    private fun checkedPage(page: Int?): Int =
        (page ?: ActivityLogService.DEFAULT_PAGE).also {
            if (it < 0) {
                throw ResponseStatusException(HttpStatus.BAD_REQUEST, "page out of range")
            }
        }

    private fun checkedPageSize(pageSize: Int?): Int =
        (pageSize ?: ActivityLogService.DEFAULT_PAGE_SIZE).also {
            if (it !in 1..ActivityLogService.MAX_PAGE_SIZE) {
                throw ResponseStatusException(HttpStatus.BAD_REQUEST, "page out of range")
            }
        }
}
