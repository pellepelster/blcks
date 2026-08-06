package de.solidblocks.cloud.backend.deployment

import de.solidblocks.cloud.backend.deployment.model.CreateDeploymentRequest
import de.solidblocks.cloud.backend.deployment.model.DeploymentEnvironmentResponse
import de.solidblocks.cloud.backend.deployment.model.DeploymentResponse
import de.solidblocks.cloud.backend.deployment.model.DeploymentServerResponse
import de.solidblocks.cloud.backend.deployment.model.DeploymentServiceResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.entities.DeploymentId
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.resources.ResourcePermissions
import io.swagger.v3.oas.annotations.Operation
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class DeploymentsController(
    private val deploymentService: DeploymentService,
) {
    @Operation(operationId = "listDeployments")
    @GetMapping(value = ["/deployments"])
    fun list(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): List<DeploymentResponse> = deploymentService.list(permissions(principal)).map { it.toResponse() }

    @Operation(operationId = "getDeployment")
    @GetMapping(value = ["/deployments/{id}"])
    fun get(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): DeploymentResponse =
        (
            deploymentService.get(DeploymentId(id), permissions(principal))
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        ).toResponse()

    @Operation(operationId = "createDeployment")
    @PostMapping(value = ["/deployments"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun create(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @RequestBody request: CreateDeploymentRequest,
    ): DeploymentResponse =
        try {
            deploymentService
                .create(ServiceId(request.service), EnvironmentId(request.environment), request.version, permissions(principal))
                .toResponse()
        } catch (exception: IllegalArgumentException) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, exception.message)
        }

    private fun permissions(principal: SolidblocksJwtPrincipal) = ResourcePermissions.tenantPermissions(principal.tenantName)

    private fun DeploymentEntity.toResponse() =
        DeploymentResponse(
            id = id.uuid.toString(),
            resourceId = resourceId.id,
            service = DeploymentServiceResponse(service.id.uuid.toString(), service.name.name, service.type),
            servers = servers.map { DeploymentServerResponse(it.id.uuid.toString(), it.resourceId.id) },
            environment =
                DeploymentEnvironmentResponse(
                    environment.id.uuid.toString(),
                    environment.name.name,
                    environment.tenant.name.name,
                ),
            version = version,
            status = status.status.name,
            health = health.status.name,
            created = created,
            supersededBy = supersededBy?.resourceId?.id,
        )
}
