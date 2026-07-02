package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.server.model.CreateServerRequest
import de.solidblocks.cloud.backend.server.model.ServerResponse
import de.solidblocks.cloud.backend.server.model.ServerTypeResponse
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.servertypes.ServerTypeEntity
import io.swagger.v3.oas.annotations.Operation
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class ServersController(
    private val serversService: ServersService,
    private val serverTypeService: ServerTypeService,
) {
    @Operation(operationId = "listServers")
    @GetMapping(value = ["/servers"])
    fun list(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): List<ServerResponse> = serversService.list(principal.tenant, permissions(principal)).map { it.toResponse() }

    @Operation(operationId = "createServer")
    @PostMapping(value = ["/servers"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun create(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @RequestBody request: CreateServerRequest,
    ): ServerResponse =
        try {
            serversService.create(principal.tenant, request.name, request.serverType, permissions(principal)).toResponse()
        } catch (exception: IllegalArgumentException) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, exception.message)
        }

    @Operation(operationId = "listServerTypes")
    @GetMapping(value = ["/server-types"])
    fun listServerTypes(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): List<ServerTypeResponse> = serverTypeService.list(permissions(principal)).map { it.toResponse() }

    private fun permissions(principal: SolidblocksJwtPrincipal) = ResourcePermissions.tenantPermissions(principal.tenantName)

    private fun ServerView.toResponse() =
        ServerResponse(
            id = server.id.uuid.toString(),
            resourceId = server.resourceId.id,
            name = server.name,
            serverType = serverType.name.name,
            providerName = serverType.provider.name.name,
            providerType = serverType.provider.type,
            cpus = serverType.cpus,
            memory = serverType.memory,
            diskSize = serverType.diskSize,
            diskType = serverType.diskType.literal,
            status = server.serverStatus.literal,
            environment = environment?.name?.name,
        )

    private fun ServerTypeEntity.toResponse() =
        ServerTypeResponse(
            name = name.name,
            providerName = provider.name.name,
            providerType = provider.type,
            cpus = cpus,
            memory = memory,
            diskSize = diskSize,
            diskType = diskType.literal,
        )
}
