package de.solidblocks.cloud.controller.services.keycloakstandalone

import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.controller.service.ServiceManagerRegistry
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.service.model.ServiceResponse
import de.solidblocks.cloud.controller.service.model.toResponse
import de.solidblocks.cloud.controller.services.keycloakstandalone.model.CreateKeycloakStandaloneRequest
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import de.solidblocks.cloud.controller.service.model.toResponse as capabilitiesToResponse

/**
 * The keycloak-standalone endpoints. Only create for now, and [KeycloakStandaloneService] refuses
 * it, so no keycloak-standalone service exists to read, update or delete.
 */
@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class KeycloakStandaloneController(
    private val serviceService: ServiceService,
    private val serviceManagerRegistry: ServiceManagerRegistry,
) {
    @Operation(operationId = "createKeycloakStandaloneService")
    @PostMapping(value = ["/services/keycloak-standalone"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    @ResponseStatus(HttpStatus.CREATED)
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "Keycloak service created"),
        ApiResponse(
            responseCode = "400",
            description = "Name validation failed, or the service type is not available",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun create(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @RequestBody request: CreateKeycloakStandaloneRequest,
    ): ServiceResponse =
        serviceService
            .create(principal.tenant, KeycloakStandaloneService.TYPE, request.name, emptyMap(), principal.permissions())
            .toResponse(serviceManagerRegistry.capabilities(KeycloakStandaloneService.TYPE).capabilitiesToResponse(), emptyList())
}
