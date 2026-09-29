package de.solidblocks.cloud.backend.environment

import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.cloud.backend.environment.model.EnvironmentMaintenanceWindowResponse
import de.solidblocks.cloud.backend.environment.model.MaintenanceWindowRequest
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

/**
 * The maintenance window of an environment: when blcks may disrupt its machines. A controller of
 * its own, so its delete can be the `delete` the controller conventions ask for, beside the
 * environment's own `requestDeletion`.
 */
@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
@Tag(name = "environments-controller")
class EnvironmentMaintenanceWindowController(
    private val maintenanceWindowService: EnvironmentMaintenanceWindowService,
) {
    /**
     * The maintenance window of the environment, the bounds a window has to keep, and the next
     * time it opens. An environment without a window answers `window: null`.
     */
    @Operation(operationId = "getEnvironmentMaintenanceWindow")
    @GetMapping(value = ["/environments/{id}/maintenance-window"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "The maintenance window of the environment"),
        ApiResponse(responseCode = "404", description = "No such environment"),
    )
    fun get(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): EnvironmentMaintenanceWindowResponse =
        maintenanceWindowService.get(EnvironmentId(id), principal.permissions())
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

    /** Sets the maintenance window of the environment, replacing the one it had. */
    @Operation(operationId = "setEnvironmentMaintenanceWindow")
    @PutMapping(value = ["/environments/{id}/maintenance-window"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Maintenance window set"),
        ApiResponse(
            responseCode = "400",
            description = "The window is invalid, outside the limits, or the environment is deleted",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
        ApiResponse(responseCode = "404", description = "No such environment"),
    )
    fun set(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @RequestBody request: MaintenanceWindowRequest,
    ): EnvironmentMaintenanceWindowResponse =
        maintenanceWindowService.set(EnvironmentId(id), request, principal.permissions())
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

    /** Removes the maintenance window of the environment. Removing a window it does not have is not an error. */
    @Operation(operationId = "removeEnvironmentMaintenanceWindow")
    @DeleteMapping(value = ["/environments/{id}/maintenance-window"])
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @ApiResponses(
        ApiResponse(responseCode = "204", description = "Maintenance window removed"),
        ApiResponse(
            responseCode = "400",
            description = "The environment is deleted",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
        ApiResponse(responseCode = "404", description = "No such environment"),
    )
    fun delete(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ) {
        if (!maintenanceWindowService.remove(EnvironmentId(id), principal.permissions())) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND)
        }
    }
}
