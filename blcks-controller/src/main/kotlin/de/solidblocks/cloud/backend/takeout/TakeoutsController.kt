package de.solidblocks.cloud.backend.takeout

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TakeoutId
import de.solidblocks.cloud.backend.download.blobDownload
import de.solidblocks.cloud.backend.model.PagedResponse
import de.solidblocks.cloud.backend.model.Paging
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.model.toPagedResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.takeout.model.CreateTakeoutRequest
import de.solidblocks.cloud.backend.takeout.model.TakeoutResponse
import de.solidblocks.cloud.backend.takeout.model.toResponse
import de.solidblocks.cloud.model.takeouts.TakeoutEntity
import de.solidblocks.cloud.model.takeouts.TakeoutStatus
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import org.springframework.core.io.Resource
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class TakeoutsController(
    private val takeoutService: TakeoutService,
) {
    /**
     * Exports either a whole service - the deployment it runs in the named environment, or in its
     * only one - or the deployment named, which a deployment page asks for. Exactly one of the
     * two, and an environment beside a deployment is refused, because the deployment fixes it.
     */
    @Operation(operationId = "createTakeout")
    @PostMapping(value = ["/takeouts"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    @ResponseStatus(HttpStatus.CREATED)
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "Takeout started"),
        ApiResponse(
            responseCode = "400",
            description = "Neither a service nor a deployment is named, or both are, or the environment does not hold the service",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun create(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @RequestBody request: CreateTakeoutRequest,
    ): TakeoutResponse {
        val takeout =
            when {
                request.service != null && request.deployment != null ->
                    throw ResponseStatusException(HttpStatus.BAD_REQUEST, "name either a service or a deployment, not both")

                request.deployment != null && request.environment != null ->
                    throw ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "a deployment already has its environment, name only the deployment",
                    )

                request.deployment != null ->
                    takeoutService.request(DeploymentId(request.deployment), principal.permissions())

                request.service != null ->
                    takeoutService.request(ServiceId(request.service), request.environment, principal.permissions())

                else -> throw ResponseStatusException(HttpStatus.BAD_REQUEST, "name the service or the deployment to take a takeout of")
            }

        return takeout.toResponse(takeoutService.expiresAt(takeout))
    }

    /**
     * Every takeout the caller may see, or those of one [service] or one [deployment]. A service's
     * list spans all its deployments, so a redeploy hides no earlier export.
     *
     * [environment] narrows a service's list to the takeouts it holds in that one environment, and
     * spans every deployment it had there for the same reason.
     */
    @Operation(operationId = "listTakeouts")
    @GetMapping(value = ["/takeouts"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "A page of the takeouts"),
        ApiResponse(responseCode = "400", description = "A page or page size out of range"),
    )
    fun list(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @RequestParam(required = false) service: UUID?,
        @RequestParam(required = false) deployment: UUID?,
        @RequestParam(required = false) environment: UUID?,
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
    ): PagedResponse<TakeoutResponse> =
        takeoutService
            .page(
                permissions = principal.permissions(),
                page = Paging.page(page),
                pageSize = Paging.pageSize(pageSize),
                service = service?.let { ServiceId(it) },
                deployment = deployment?.let { DeploymentId(it) },
                environment = environment?.let { EnvironmentId(it) },
            ).toPagedResponse { it.toResponse(takeoutService.expiresAt(it)) }

    /**
     * The takeout itself; the archive is served from `/takeouts/{id}`, which is why this
     * sits on a sub-path rather than sharing one url with two representations.
     */
    @Operation(operationId = "getTakeout")
    @GetMapping(value = ["/takeouts/{id}/status"])
    fun status(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): TakeoutResponse =
        (
            takeoutService.get(TakeoutId(id), principal.permissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        ).let { it.toResponse(takeoutService.expiresAt(it)) }

    /**
     * Streams the archive out of the blob store, answering a `Range` request with the requested
     * slice: a takeout is as large as the service's data, so an interrupted download is resumed
     * rather than restarted (see blobDownload).
     */
    @Operation(operationId = "downloadTakeout")
    @GetMapping(value = ["/takeouts/{id}"], produces = [MediaType.APPLICATION_OCTET_STREAM_VALUE])
    @ApiResponses(
        ApiResponse(
            responseCode = "200",
            description = "The takeout archive",
            content = [
                Content(
                    mediaType = MediaType.APPLICATION_OCTET_STREAM_VALUE,
                    schema = Schema(type = "string", format = "binary"),
                ),
            ],
        ),
        ApiResponse(responseCode = "206", description = "The requested slice of the archive", content = [Content()]),
        ApiResponse(responseCode = "404", description = "No such takeout", content = [Content()]),
        ApiResponse(responseCode = "409", description = "The takeout is not finished", content = [Content()]),
        ApiResponse(responseCode = "410", description = "The archive is gone", content = [Content()]),
        ApiResponse(responseCode = "416", description = "The range starts past the archive's end", content = [Content()]),
    )
    fun download(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @RequestHeader(HttpHeaders.RANGE, required = false) range: String?,
    ): ResponseEntity<Resource> {
        // the permission filter is part of this lookup, so another tenant's takeout is
        // simply not found - takeout ids are time ordered and partly guessable
        val takeout =
            takeoutService.get(TakeoutId(id), principal.permissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        val download =
            takeoutService.download(TakeoutId(id), principal.permissions())
                ?: throw ResponseStatusException(status(takeout), "the takeout is '${takeout.status.status}'")

        return blobDownload(
            filename = fileName(download),
            sizeBytes = checkNotNull(download.sizeBytes) { "finished takeout ${download.resourceId.id} has no size" },
            rangeHeader = range,
            open = { takeoutService.open(download) },
            openRange = { offset, length -> takeoutService.openRange(download, offset, length) },
        ) ?: throw ResponseStatusException(HttpStatus.GONE, "the archive is gone")
    }

    /**
     * Only reached when there is no archive to send. Not yet is a conflict the caller can retry out
     * of; gone is permanent. A `finished` takeout lands here only when its file is missing, which
     * reads as expired from the caller's side.
     */
    private fun status(takeout: TakeoutEntity) =
        when (takeout.status.status) {
            TakeoutStatus.expired, TakeoutStatus.finished -> HttpStatus.GONE
            else -> HttpStatus.CONFLICT
        }

    /** Constrained separately from the entity name rules: this lands in a response header. */
    private fun fileName(takeout: TakeoutEntity) =
        "takeout-${takeout.service.name.name.replace(FILE_NAME_UNSAFE, "-")}-${takeout.resourceId.id}.zip"

    companion object {
        private val FILE_NAME_UNSAFE = Regex("[^a-zA-Z0-9._-]")
    }
}
