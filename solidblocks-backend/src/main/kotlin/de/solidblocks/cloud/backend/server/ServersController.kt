package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.server.model.AssignServerDeploymentRequest
import de.solidblocks.cloud.backend.server.model.CreateServerRequest
import de.solidblocks.cloud.backend.server.model.ServerDeploymentResponse
import de.solidblocks.cloud.backend.server.model.ServerResponse
import de.solidblocks.cloud.backend.server.model.ServerTypeResponse
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.model.entities.DeploymentId
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servertypes.ServerTypeEntity
import io.swagger.v3.oas.annotations.Operation
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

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

    @Operation(operationId = "assignServerDeployment")
    @PutMapping(value = ["/servers/{id}/deployment"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun assignDeployment(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @RequestBody request: AssignServerDeploymentRequest,
    ): ServerResponse {
        serversService.get(ServerId(id), permissions(principal))
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        return try {
            serversService
                .assignDeployment(ServerId(id), DeploymentId(request.deployment), permissions(principal))
                .toResponse()
        } catch (exception: IllegalArgumentException) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, exception.message)
        }
    }

    @Operation(operationId = "unassignServerDeployment")
    @DeleteMapping(value = ["/servers/{id}/deployment"])
    fun unassignDeployment(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): ServerResponse {
        serversService.get(ServerId(id), permissions(principal))
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        return serversService.unassignDeployment(ServerId(id), permissions(principal)).toResponse()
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
            deployment =
                (server as? EnvironmentServerEntity)?.deployment?.let {
                    ServerDeploymentResponse(it.id.uuid.toString(), it.resourceId.id)
                },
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
