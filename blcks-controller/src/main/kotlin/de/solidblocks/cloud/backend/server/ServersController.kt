package de.solidblocks.cloud.backend.server

import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerTypeId
import de.solidblocks.cloud.backend.model.PagedResponse
import de.solidblocks.cloud.backend.model.Paging
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.model.toPagedResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.server.model.CreateServerRequest
import de.solidblocks.cloud.backend.server.model.ServerResponse
import de.solidblocks.cloud.backend.server.model.ServerTypeResponse
import de.solidblocks.cloud.backend.server.model.toResponse
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.backend.syft.ServerSbomService
import de.solidblocks.cloud.backend.syft.model.ServerSbomPackageResponse
import de.solidblocks.cloud.backend.syft.model.toResponse
import de.solidblocks.cloud.model.servers.BaseServerEntity
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class ServersController(
    private val serverService: ServerService,
    private val serverTypeService: ServerTypeService,
    private val serverSbomService: ServerSbomService,
) {
    @Operation(operationId = "listServers")
    @GetMapping(value = ["/servers"])
    fun list(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): List<ServerResponse> = serverService.list(principal.tenant, principal.permissions()).map { it.toResponse() }

    /**
     * The packages every server of the tenant has installed, as their newest SBOMs report them.
     * Each row names the server it came from. Only the newest report of a server is read.
     *
     * One server's own packages are read at `/servers/{id}/sbom`, the way every other thing that
     * belongs to one entity is addressed.
     *
     * [search] keeps the packages whose name, version or package URL contain it, ignoring case.
     * [page] is 0-based and [pageSize] is held to [ServerSbomService.MAX_PAGE_SIZE].
     *
     * Mapped before `/servers/{id}`, because a literal segment is more specific than a template.
     */
    @Operation(operationId = "listTenantServerSbom")
    @GetMapping(value = ["/servers/sbom"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "A page of the packages the tenant's servers report"),
        ApiResponse(responseCode = "400", description = "A page or page size out of range"),
    )
    fun tenantSbom(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @RequestParam(required = false) search: String? = null,
        @Parameter(
            description = "The 0-based page to read; the first page when left out.",
            schema = Schema(type = "integer", format = "int32", minimum = "0", defaultValue = "0"),
        )
        @RequestParam(required = false) page: Int? = null,
        @Parameter(
            description = "How many entries the page holds; at most 25, and 25 when left out.",
            schema = Schema(type = "integer", format = "int32", minimum = "1", maximum = "25", defaultValue = "25"),
        )
        @RequestParam(required = false) pageSize: Int? = null,
    ): PagedResponse<ServerSbomPackageResponse> =
        sbomPage(
            servers = serverService.list(principal.tenant, principal.permissions()).map { it.server },
            search = search,
            page = page,
            pageSize = pageSize,
        )

    /**
     * The packages one server has installed, as its newest SBOM reports it, which is what the
     * server's own SBOM tab reads. An id that resolves to nothing is a 404, not an empty page,
     * which would claim the server reported nothing.
     *
     * [search] keeps the packages whose name, version or package URL contain it, ignoring case.
     * [page] is 0-based and [pageSize] is held to [ServerSbomService.MAX_PAGE_SIZE].
     */
    @Operation(operationId = "listServerSbom")
    @GetMapping(value = ["/servers/{id}/sbom"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "A page of the packages the server reports"),
        ApiResponse(responseCode = "400", description = "A page or page size out of range"),
        ApiResponse(responseCode = "404", description = "No such server"),
    )
    fun sbom(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @RequestParam(required = false) search: String? = null,
        @Parameter(
            description = "The 0-based page to read; the first page when left out.",
            schema = Schema(type = "integer", format = "int32", minimum = "0", defaultValue = "0"),
        )
        @RequestParam(required = false) page: Int? = null,
        @Parameter(
            description = "How many entries the page holds; at most 25, and 25 when left out.",
            schema = Schema(type = "integer", format = "int32", minimum = "1", maximum = "25", defaultValue = "25"),
        )
        @RequestParam(required = false) pageSize: Int? = null,
    ): PagedResponse<ServerSbomPackageResponse> {
        val view =
            serverService.get(ServerId(id), principal.permissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        return sbomPage(servers = listOf(view.server), search = search, page = page, pageSize = pageSize)
    }

    /** The one page both SBOM reads answer, so the two differ only in which servers they cover. */
    private fun sbomPage(
        servers: List<BaseServerEntity>,
        search: String?,
        page: Int?,
        pageSize: Int?,
    ): PagedResponse<ServerSbomPackageResponse> =
        serverSbomService
            .packages(
                servers = servers,
                search = search,
                page = Paging.page(page),
                pageSize = Paging.pageSize(pageSize, max = ServerSbomService.MAX_PAGE_SIZE, default = ServerSbomService.MAX_PAGE_SIZE),
            ).toPagedResponse { it.toResponse() }

    @Operation(operationId = "getServer")
    @GetMapping(value = ["/servers/{id}"])
    fun get(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): ServerResponse =
        (
            serverService.get(ServerId(id), principal.permissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        ).toResponse()

    @Operation(operationId = "createServer")
    @PostMapping(value = ["/servers"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @RequestBody request: CreateServerRequest,
    ): ServerResponse =
        serverService
            .create(principal.tenant, request.name, ServerTypeId(request.serverType), principal.permissions())
            .toResponse()

    /**
     * Asks for the server to be destroyed, and answers it with the request recorded. A server still
     * running a deployed service is refused as a validation error: the deployment goes first.
     */
    @Operation(operationId = "requestServerDeletion")
    @DeleteMapping(value = ["/servers/{id}"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Deletion requested"),
        ApiResponse(
            responseCode = "400",
            description = "A service is still deployed on the server, or it is already deleted",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun requestDeletion(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): ServerResponse {
        serverService.requestDeletion(ServerId(id), principal.permissions())
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        return (
            serverService.get(ServerId(id), principal.permissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        ).toResponse()
    }

    @Operation(operationId = "listServerTypes")
    @GetMapping(value = ["/server-types"])
    fun listServerTypes(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): List<ServerTypeResponse> = serverTypeService.list(principal.permissions()).map { it.toResponse() }
}
