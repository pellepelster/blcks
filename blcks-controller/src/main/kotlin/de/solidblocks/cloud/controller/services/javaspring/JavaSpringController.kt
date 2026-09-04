package de.solidblocks.cloud.controller.services.javaspring

import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.controller.service.ServiceEnvironmentStatusService
import de.solidblocks.cloud.controller.service.ServiceManagerRegistry
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.service.model.ServiceEnvironmentStatusResponse
import de.solidblocks.cloud.controller.service.model.ServiceLinkConfiguration
import de.solidblocks.cloud.controller.services.javaspring.JavaSpringService
import de.solidblocks.cloud.controller.services.javaspring.model.CreateJavaSpringRequest
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringEndpointResponse
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringPort
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringResponse
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig
import de.solidblocks.cloud.controller.services.javaspring.model.UpdateJavaSpringRequest
import de.solidblocks.cloud.controller.services.javaspring.model.toResponse
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.services.ServiceEntity
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.util.UUID
import de.solidblocks.cloud.controller.service.model.toResponse as capabilitiesToResponse

/**
 * The java-spring endpoints, next to the other service types under `/services`. A java-spring
 * service is its name and nothing else, so there is no update path - the name is immutable, and
 * a service is deleted through the generic services endpoint.
 */
@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class JavaSpringController(
    private val serviceService: ServiceService,
    private val serviceManagerRegistry: ServiceManagerRegistry,
    private val environmentStatusService: ServiceEnvironmentStatusService,
    private val deploymentService: DeploymentService,
    private val javaSpringService: JavaSpringService,
) {
    @Operation(operationId = "listJavaSpringServices")
    @GetMapping(value = ["/services/java-spring"])
    fun list(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): List<JavaSpringResponse> {
        val permissions = principal.permissions()
        // one read for the whole list rather than a lookup per row
        val environments = environmentStatusService.forTenant(principal.tenant, permissions)

        return serviceService
            .listByType(principal.tenant, JavaSpringService.TYPE, permissions)
            .map { it.withConfiguration(permissions, environments[it.id.uuid.toString()].orEmpty()) }
    }

    /**
     * The service, with its configuration as of [version] - the newest when it is left out.
     *
     * Only the stored configuration is versioned. Name, status, health and `updated` describe
     * the service as it is now, so this is what the editor wrote at that version, not a full
     * snapshot of the service at the time (see `ServiceService.getConfiguration`).
     */
    @Operation(operationId = "getJavaSpringService")
    @GetMapping(value = ["/services/java-spring/{id}"])
    fun get(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @RequestParam(required = false) version: Int? = null,
    ): JavaSpringResponse {
        val permissions = principal.permissions()
        val service =
            serviceService.get(ServiceId(id), permissions)?.takeIf { it.type == JavaSpringService.TYPE }
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        // a version that was never written reads as null; the newest read cannot, since a
        // service is born at version 0 with a document
        val configuration =
            serviceService.getConfiguration(service.id, permissions, version)
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        return service.toResponse(
            configuration,
            service.capabilities(),
            environmentStatusService.forService(service.id, permissions),
            service.endpoints(permissions),
        )
    }

    @Operation(operationId = "createJavaSpringService")
    @PostMapping(value = ["/services/java-spring"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    @ResponseStatus(HttpStatus.CREATED)
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "Java Spring service created"),
        ApiResponse(
            responseCode = "400",
            description = "Name validation failed",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun create(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @RequestBody request: CreateJavaSpringRequest,
    ): JavaSpringResponse =
        serviceService
            .create(principal.tenant, JavaSpringService.TYPE, request.name, emptyMap(), principal.permissions())
            .withConfiguration(principal.permissions())

    @Operation(operationId = "updateJavaSpringService")
    @PutMapping(value = ["/services/java-spring/{id}"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Java Spring service updated"),
        ApiResponse(
            responseCode = "400",
            description = "Configuration validation failed",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun update(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @RequestBody request: UpdateJavaSpringRequest,
    ): JavaSpringResponse {
        val permissions = principal.permissions()
        serviceService.get(ServiceId(id), permissions)?.takeIf { it.type == JavaSpringService.TYPE }
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        // the selected jar is stored as its artifact id; the manager checks it is one of this
        // service's own before the update goes through. Only what was posted reaches the
        // update, which merges it over the stored configuration.
        val configuration =
            buildMap {
                put(JavaSpringServiceConfig.ARTIFACT, request.artifact.orEmpty())
                request.ports?.let { ports ->
                    put(
                        JavaSpringServiceConfig.PORTS,
                        JavaSpringServiceConfig.portAttributes(ports.map { JavaSpringPort(it.port, it.protocol, it.public) }),
                    )
                }
                request.structuredLogging?.let { put(JavaSpringServiceConfig.STRUCTURED_LOGGING, it) }
                request.links?.let { links ->
                    put(
                        JavaSpringServiceConfig.LINKS,
                        JavaSpringServiceConfig.linkAttributes(
                            links.map { ServiceLinkConfiguration(ServiceId(it.service), it.groups.toSet()) },
                        ),
                    )
                }
            }

        val updated =
            serviceService.update(ServiceId(id), configuration, permissions)
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        return updated.withConfiguration(permissions)
    }

    /** What this type can do, which the conversion cannot read for itself. */
    private fun ServiceEntity.capabilities() = serviceManagerRegistry.capabilities(type).capabilitiesToResponse()

    /**
     * Where the service is reached, one entry per environment it runs in now. The address itself
     * is the service manager's to decide - it is the same rule that decides what the machine was
     * told to serve - so this only names the rollouts and asks for each.
     */
    private fun ServiceEntity.endpoints(permissions: ResourcePermissions) =
        deploymentService
            .listActive(id, permissions)
            .map {
                JavaSpringEndpointResponse(
                    environmentId =
                        it.environment.id.uuid
                            .toString(),
                    environmentName = it.environment.name.name,
                    deployment = it.id.uuid.toString(),
                    url = javaSpringService.endpointUrl(it),
                )
            }.sortedBy { it.environmentName }

    /**
     * Reads the newest stored configuration, which the conversion cannot do for itself.
     * [environmentStatus] is read by the caller: a list reads it once for every service it holds.
     */
    private fun ServiceEntity.withConfiguration(
        permissions: ResourcePermissions,
        environmentStatus: List<ServiceEnvironmentStatusResponse> = environmentStatusService.forService(id, permissions),
    ): JavaSpringResponse =
        toResponse(
            serviceService.getConfiguration(id, permissions).orEmpty(),
            capabilities(),
            environmentStatus,
            endpoints(permissions),
        )
}
