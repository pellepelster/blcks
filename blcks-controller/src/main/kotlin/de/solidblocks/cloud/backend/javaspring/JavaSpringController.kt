package de.solidblocks.cloud.backend.javaspring

import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.backend.javaspring.model.CreateJavaSpringRequest
import de.solidblocks.cloud.backend.javaspring.model.JavaSpringResponse
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.service.JavaSpringService
import de.solidblocks.cloud.backend.service.ServiceService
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
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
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
            .map { it.toResponse() }

    @Operation(operationId = "getJavaSpringService")
    @GetMapping(value = ["/services/java-spring/{id}"])
    fun get(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): JavaSpringResponse =
        serviceService
            .get(ServiceId(id), principal.permissions())
            ?.takeIf { it.type == JavaSpringService.TYPE }
            ?.toResponse()
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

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
            .toResponse()

    private fun ServiceEntity.toResponse() =
        JavaSpringResponse(
            id = id.uuid.toString(),
            name = name.name,
            type = type,
            status = status.status,
            statusTone = status.status.tone,
            health = health.status.name,
            created = created,
            updated = updated,
        )
}
