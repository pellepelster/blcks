package de.solidblocks.cloud.controller.services.javaspring

import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.service.JavaSpringService
import de.solidblocks.cloud.backend.service.ServiceService
import de.solidblocks.cloud.controller.services.javaspring.model.CreateJavaSpringRequest
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringPortResponse
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringResponse
import de.solidblocks.cloud.controller.services.javaspring.model.UpdateJavaSpringRequest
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

/**
 * The java-spring endpoints, next to the other service types under `/services`. A java-spring
 * service is its name and nothing else, so there is no update path - the name is immutable, and
 * a service is deleted through the generic services endpoint.
 */
@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class JavaSpringController(
    private val serviceService: ServiceService,
) {
    @Operation(operationId = "listJavaSpringServices")
    @GetMapping(value = ["/services/java-spring"])
    fun list(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): List<JavaSpringResponse> =
        serviceService
            .listByType(principal.tenant, JavaSpringService.TYPE, principal.permissions())
            .map { it.toResponse(principal.permissions()) }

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

        return service.toResponse(configuration)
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
            .toResponse(principal.permissions())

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
                put(JavaSpringService.ARTIFACT, request.artifact.orEmpty())
                request.ports?.let { ports ->
                    // the configuration keeps option values as strings, the port included
                    put(JavaSpringService.PORTS, ports.map { mapOf("port" to it.port.toString(), "protocol" to it.protocol) })
                }
                request.structuredLogging?.let { put(JavaSpringService.STRUCTURED_LOGGING, it) }
            }

        val updated =
            serviceService.update(ServiceId(id), configuration, permissions)
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        return updated.toResponse(permissions)
    }

    private fun ServiceEntity.toResponse(permissions: ResourcePermissions): JavaSpringResponse =
        toResponse(serviceService.getConfiguration(id, permissions).orEmpty())

    private fun ServiceEntity.toResponse(configuration: Map<String, Any>): JavaSpringResponse =
        JavaSpringResponse(
            id = id.uuid.toString(),
            name = name.name,
            type = type,
            status = status.status,
            statusTone = status.status.tone,
            health = health.status.name,
            created = created,
            updated = updated,
            artifact = (configuration[JavaSpringService.ARTIFACT] as? String)?.takeIf { it.isNotBlank() },
            ports =
                (configuration[JavaSpringService.PORTS] as? List<*>).orEmpty().mapNotNull { entry ->
                    val item = entry as? Map<*, *> ?: return@mapNotNull null
                    val port = item["port"]?.toString()?.toIntOrNull() ?: return@mapNotNull null
                    JavaSpringPortResponse(port, item["protocol"]?.toString().orEmpty())
                },
            structuredLogging = configuration[JavaSpringService.STRUCTURED_LOGGING] as? Boolean ?: false,
        )
}
