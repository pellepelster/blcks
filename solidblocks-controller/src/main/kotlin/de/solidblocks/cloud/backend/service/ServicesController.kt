package de.solidblocks.cloud.backend.service

import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.service.model.CreateServiceRequest
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.backend.service.model.ServiceResponse
import de.solidblocks.cloud.backend.service.model.ServiceStatusResponse
import de.solidblocks.cloud.backend.service.model.ServiceVersionResponse
import de.solidblocks.cloud.backend.service.model.UpdateServiceRequest
import de.solidblocks.cloud.backend.service.model.ValidateWizardStepRequest
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.status.EntityStatus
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
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class ServicesController(
    private val servicesService: ServicesService,
    private val serviceManagerRegistry: ServiceManagerRegistry,
    private val entityStatusService: EntityStatusService,
) {
    @Operation(operationId = "createFromWizard")
    @PostMapping(value = ["/services/wizard"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun create(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @RequestBody request: CreateServiceRequest,
    ): ServiceResponse =
        servicesService
            .createFromWizard(
                principal.tenant,
                request.type,
                request.name,
                request.configuration,
                principal.permissions(),
            ).toResponse()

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
        servicesService.validateWizardStep(request.type, request.stepId, request.attributes)
    }

    @GetMapping(value = ["/services"])
    fun list(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): List<ServiceResponse> = servicesService.list(principal.tenant, principal.permissions()).map { it.toResponse() }

    @GetMapping(value = ["/services/wizard/configuration"])
    fun uiConfigurations(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): List<ServiceFrontendConfiguration> = serviceManagerRegistry.frontendConfigurations()

    @GetMapping(value = ["/services/{id}"])
    fun get(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): ServiceResponse {
        val permissions = principal.permissions()
        val service =
            servicesService.get(ServiceId(id), permissions) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        return service.toResponse(servicesService.getConfiguration(ServiceId(id), permissions) ?: emptyMap())
    }

    @Operation(operationId = "getServiceStatus")
    @GetMapping(value = ["/services/{id}/status"])
    fun status(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): ServiceStatusResponse {
        val permissions = principal.permissions()
        val service =
            servicesService.get(ServiceId(id), permissions) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        val status = entityStatusService.latest(ServiceId(id))
        return ServiceStatusResponse(
            status = status?.status?.name ?: EntityStatus.unknown.name,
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
            servicesService.listConfigurationVersions(ServiceId(id), principal.permissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        ).map { ServiceVersionResponse(it.version, it.timestamp) }

    @PutMapping(value = ["/services/{id}"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun update(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @RequestBody request: UpdateServiceRequest,
    ): ServiceResponse {
        val permissions = principal.permissions()
        val service =
            servicesService.update(ServiceId(id), request.configuration, permissions)
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        return service.toResponse(servicesService.getConfiguration(ServiceId(id), permissions) ?: emptyMap())
    }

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
        if (!servicesService.delete(ServiceId(id), principal.permissions())) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND)
        }
    }

    private fun ServiceEntity.toResponse(configuration: Map<String, Any> = emptyMap()) =
        ServiceResponse(
            id = id.uuid.toString(),
            name = name.name,
            type = type,
            status = entityStatusService.latest(id)?.status?.name ?: EntityStatus.unknown.name,
            health = health.status.name,
            created = created,
            updated = updated,
        ).apply { this.configuration.putAll(configuration) }
}
