package de.solidblocks.cloud.backend.service

import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.service.model.CreateServiceRequest
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.backend.service.model.ServiceResponse
import de.solidblocks.cloud.backend.service.model.ServiceStatusResponse
import de.solidblocks.cloud.backend.service.model.ServiceVersionResponse
import de.solidblocks.cloud.backend.service.model.ValidateWizardStepRequest
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServiceStatus
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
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
class ServicesController(
    private val serviceService: ServiceService,
    private val serviceManagerRegistry: ServiceManagerRegistry,
    private val entityStatusService: EntityStatusService,
) {
    @Operation(operationId = "createFromWizard")
    @PostMapping(value = ["/services/wizard"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun create(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @RequestBody request: CreateServiceRequest,
    ): ServiceResponse =
        serviceService
            .createFromWizard(
                principal.tenant,
                request.type,
                request.name,
                request.configuration,
                principal.permissions(),
            ).toResponse()

    @Operation(operationId = "validateWizardStep")
    @PostMapping(value = ["/services/wizard/validate-step"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Step is valid"),
        ApiResponse(
            responseCode = "400",
            description = "Step validation failed",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun validateWizardStep(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @RequestBody request: ValidateWizardStepRequest,
    ) {
        serviceService.validateWizardStep(request.type, request.stepId, request.attributes)
    }

    @Operation(operationId = "list")
    @GetMapping(value = ["/services"])
    fun list(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): List<ServiceResponse> = serviceService.list(principal.tenant, principal.permissions()).map { it.toResponse() }

    @Operation(operationId = "uiConfigurations")
    @GetMapping(value = ["/services/wizard/configuration"])
    fun uiConfigurations(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): List<ServiceFrontendConfiguration> = serviceManagerRegistry.frontendConfigurations()

    @Operation(operationId = "getServiceStatus")
    @GetMapping(value = ["/services/{id}/status"])
    fun status(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): ServiceStatusResponse {
        val permissions = principal.permissions()
        val service =
            serviceService.get(ServiceId(id), permissions) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        val status = entityStatusService.latest(service)
        return ServiceStatusResponse(
            status = status?.status ?: ServiceStatus.unknown,
            statusTone = (status?.status ?: ServiceStatus.unknown).tone,
            health = service.health.status.name,
            statusTimestamp = status?.timestamp,
            healthTimestamp = service.health.timestamp,
        )
    }

    @Operation(operationId = "getServiceVersions")
    @GetMapping(value = ["/services/{id}/versions"])
    fun versions(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): List<ServiceVersionResponse> =
        (
            serviceService.listConfigurationVersions(ServiceId(id), principal.permissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        ).map { ServiceVersionResponse(it.version, it.timestamp) }

    @Operation(operationId = "delete")
    @DeleteMapping(value = ["/services/{id}"])
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @ApiResponses(
        ApiResponse(responseCode = "204", description = "Service deleted"),
        ApiResponse(
            responseCode = "400",
            description = "Service still has an active deployment",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun delete(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ) {
        if (!serviceService.delete(ServiceId(id), principal.permissions())) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND)
        }
    }

    private fun ServiceEntity.toResponse() =
        ServiceResponse(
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
