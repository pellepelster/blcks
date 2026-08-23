package de.solidblocks.cloud.backend.server

import de.solidblocks.base.entities.ServerTypeId
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.server.model.CreateServerRequest
import de.solidblocks.cloud.backend.server.model.ServerResponse
import de.solidblocks.cloud.backend.server.model.ServerTypeResponse
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.model.servertypes.ServerTypeEntity
import io.swagger.v3.oas.annotations.Operation
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class ServersController(
    private val serverService: ServerService,
    private val serverTypeService: ServerTypeService,
) {
    @Operation(operationId = "listServers")
    @GetMapping(value = ["/servers"])
    fun list(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): List<ServerResponse> = serverService.list(principal.tenant, principal.permissions()).map { it.toResponse() }

    @Operation(operationId = "createServer")
    @PostMapping(value = ["/servers"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun create(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @RequestBody request: CreateServerRequest,
    ): ServerResponse =
        serverService
            .create(principal.tenant, request.name, ServerTypeId(request.serverType), principal.permissions())
            .toResponse()

    @Operation(operationId = "listServerTypes")
    @GetMapping(value = ["/server-types"])
    fun listServerTypes(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): List<ServerTypeResponse> = serverTypeService.list(principal.permissions()).map { it.toResponse() }

    private fun ServerView.toResponse() =
        ServerResponse(
            id = server.id.uuid.toString(),
            resourceId = server.resourceId.id,
            name = server.name.name,
            serverType = serverType.name.name,
            providerName = serverType.provider.name.name,
            providerType = serverType.provider.type,
            cpus = serverType.cpus,
            memory = serverType.memory,
            diskSize = serverType.diskSize,
            diskType = serverType.diskType.literal,
            environment = environment?.name?.name,
            environmentId = environment?.id?.uuid?.toString(),
        )

    private fun ServerTypeEntity.toResponse() =
        ServerTypeResponse(
            id = id.uuid.toString(),
            name = name.name,
            providerName = provider.name.name,
            providerType = provider.type,
            cpus = cpus,
            memory = memory,
            diskSize = diskSize,
            diskType = diskType.literal,
        )
}
