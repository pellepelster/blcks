package de.solidblocks.cloud.backend.server

import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerTypeId
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.server.model.CreateServerRequest
import de.solidblocks.cloud.backend.server.model.ServerResponse
import de.solidblocks.cloud.backend.server.model.ServerTypeResponse
import de.solidblocks.cloud.backend.server.model.toResponse
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.backend.syft.ServerSbomService
import de.solidblocks.cloud.backend.syft.model.ServerSbomPackagePageResponse
import de.solidblocks.cloud.backend.syft.model.toResponse
import de.solidblocks.cloud.model.servers.BaseServerEntity
import io.swagger.v3.oas.annotations.Operation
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
     * The packages the machines have installed, as their newest SBOMs report them.
     *
     * [server] narrows the list to one machine, which is what a machine's own SBOM tab asks for;
     * left out, the list covers every machine the caller can see and each row says which machine
     * it came from. Either way only the newest report of a machine is read - what an older one
     * said is history, and a reader asking what is installed wants what is installed now.
     *
     * [search] keeps the packages whose name, version or package URL contain it, ignoring case.
     * [page] is 0-based and [pageSize] is held to [ServerSbomService.MAX_PAGE_SIZE].
     *
     * Mapped before `/servers/{id}` although both could match `/servers/sbom`: a literal segment
     * is more specific than a template, so Spring picks this one.
     */
    @Operation(operationId = "listServerSbom")
    @GetMapping(value = ["/servers/sbom"])
    fun sbom(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @RequestParam(required = false) server: UUID?,
        @RequestParam(required = false) search: String?,
        @RequestParam(required = false) page: Int?,
        @RequestParam(required = false) pageSize: Int?,
    ): ServerSbomPackagePageResponse =
        serverSbomService
            .packages(
                servers = sbomServers(principal, server),
                search = search,
                page = page ?: ServerSbomService.DEFAULT_PAGE,
                pageSize = pageSize ?: ServerSbomService.MAX_PAGE_SIZE,
            ).toResponse()

    /**
     * The machines a SBOM read covers: the one [server] names, or every machine of the workspace.
     *
     * A machine the caller cannot see is a machine that does not exist to them, so an id that
     * resolves to nothing is a 404 rather than an empty page - an empty page would say the machine
     * has reported nothing, which is not what happened.
     */
    private fun sbomServers(
        principal: SolidblocksJwtPrincipal,
        server: UUID?,
    ): List<BaseServerEntity> {
        if (server == null) {
            return serverService.list(principal.tenant, principal.permissions()).map { it.server }
        }

        val view =
            serverService.get(ServerId(server), principal.permissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        return listOf(view.server)
    }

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
    fun create(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @RequestBody request: CreateServerRequest,
    ): ServerResponse =
        serverService
            .create(principal.tenant, request.name, ServerTypeId(request.serverType), principal.permissions())
            .toResponse()

    /**
     * Asks for the machine to be destroyed, and answers the server with the request recorded. A
     * machine still running a deployed service is refused as a validation error: the deployment
     * goes first.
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
