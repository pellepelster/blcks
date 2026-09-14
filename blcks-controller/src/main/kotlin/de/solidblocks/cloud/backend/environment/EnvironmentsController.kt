package de.solidblocks.cloud.backend.environment

import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.deployment.model.toResponse
import de.solidblocks.cloud.backend.environment.model.CreateEnvironmentRequest
import de.solidblocks.cloud.backend.environment.model.EnvironmentActiveDeploymentsResponse
import de.solidblocks.cloud.backend.environment.model.EnvironmentResponse
import de.solidblocks.cloud.backend.environment.model.EnvironmentServerResponse
import de.solidblocks.cloud.backend.environment.model.toResponse
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.backend.server.model.toResponse
import de.solidblocks.cloud.controller.service.ServiceManagerRegistry
import de.solidblocks.cloud.controller.service.model.toResponse
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import org.springframework.context.annotation.Lazy
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class EnvironmentsController(
    private val environmentService: EnvironmentService,
    private val serverService: ServerService,
    private val deploymentService: DeploymentService,
    // lazy: the registry holds the managers, and one of them reaches back into deployments
    @param:Lazy private val serviceManagerRegistry: ServiceManagerRegistry,
) {
    @Operation(operationId = "listEnvironments")
    @GetMapping(value = ["/environments"])
    fun list(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): List<EnvironmentResponse> = environmentService.list(principal.tenant, principal.permissions()).map { it.toResponse() }

    @Operation(operationId = "getEnvironment")
    @GetMapping(value = ["/environments/{id}"])
    fun get(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): EnvironmentResponse =
        environmentService.get(EnvironmentId(id), principal.permissions())?.toResponse()
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

    /**
     * The machines of the environment and the services each of them runs now, which is what the
     * environment view's "Active deployments" tab reads.
     *
     * A machine with nothing on it is answered with an empty list rather than left out: the reader
     * asks what the environment holds, and an idle machine is part of that. A deployment that no
     * listed machine carries is answered in
     * [EnvironmentActiveDeploymentsResponse.withoutServer], so the grouping never drops a rollout.
     */
    @Operation(operationId = "listEnvironmentActiveDeployments")
    @GetMapping(value = ["/environments/{id}/active-deployments"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "The environment's machines and what runs on them"),
        ApiResponse(responseCode = "404", description = "No such environment"),
    )
    fun activeDeployments(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): EnvironmentActiveDeploymentsResponse {
        val environment = EnvironmentId(id)
        val permissions = principal.permissions()
        environmentService.get(environment, permissions) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        val deployments =
            deploymentService
                .listActive(environment, permissions)
                .map { it.response() }
                .sortedBy { it.service.name }
        val byServer = deployments.groupBy { it.server?.id }

        val servers =
            serverService.list(environment, permissions).map { view ->
                val server = view.toResponse()
                EnvironmentServerResponse(server, byServer[server.id].orEmpty())
            }

        return EnvironmentActiveDeploymentsResponse(
            servers = servers,
            withoutServer = deployments.filterNot { servers.any { server -> server.server.id == it.server?.id } },
        )
    }

    /** Answers the capabilities of a deployment's type from the type's own manager. */
    private fun DeploymentEntity.response() = toResponse(serviceManagerRegistry.capabilities(service.type).toResponse())

    /**
     * Adds an environment to the tenant of the caller. It is never the default one: the tenant's
     * first environment holds that, and this call does not move it.
     */
    @Operation(operationId = "createEnvironment")
    @PostMapping(value = ["/environments"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    @ResponseStatus(HttpStatus.CREATED)
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "Environment created"),
        ApiResponse(
            responseCode = "400",
            description = "The name is invalid or taken, or the tenant has no environment left to add",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun create(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @RequestBody request: CreateEnvironmentRequest,
    ): EnvironmentResponse =
        environmentService
            .create(
                tenant = principal.tenant,
                name = request.name,
                publicDefault = false,
                permissions = principal.permissions(),
            ).toResponse()

    /**
     * Asks for the environment to be deleted, and answers it with the request recorded. An
     * environment goes last: while it still holds a server or a deployed service the refusal comes
     * back as a validation error naming which.
     */
    @Operation(operationId = "requestEnvironmentDeletion")
    @DeleteMapping(value = ["/environments/{id}"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Deletion requested"),
        ApiResponse(
            responseCode = "400",
            description = "The environment still holds servers or deployed services, or is already deleted",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun requestDeletion(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): EnvironmentResponse =
        (
            environmentService.requestDeletion(EnvironmentId(id), principal.permissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        ).toResponse()
}
