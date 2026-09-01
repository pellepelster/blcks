package de.solidblocks.cloud.controller.service

import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.backend.deployment.HostMetricCharts
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.controller.service.model.ServiceLinkGroupResponse
import de.solidblocks.cloud.controller.service.model.ServiceMetricsConfigResponse
import de.solidblocks.cloud.controller.service.model.ServiceResponse
import de.solidblocks.cloud.controller.service.model.ServiceStatusResponse
import de.solidblocks.cloud.controller.service.model.ServiceVersionResponse
import de.solidblocks.cloud.controller.service.model.ValidateWizardStepRequest
import de.solidblocks.cloud.controller.service.model.metricsConfigResponse
import de.solidblocks.cloud.controller.service.model.toResponse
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
    private val serviceLinkService: ServiceLinkService,
    private val serviceManagerRegistry: ServiceManagerRegistry,
    private val entityStatusService: EntityStatusService,
) {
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
    ): List<ServiceResponse> =
        serviceService.list(principal.tenant, principal.permissions()).map {
            it.toResponse(serviceManagerRegistry.capabilities(it.type).toResponse())
        }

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

    @Operation(operationId = "getServiceLinkVariables")
    @GetMapping(value = ["/services/{id}/link-variables"])
    fun linkVariables(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): List<ServiceLinkGroupResponse> =
        (
            serviceLinkService.groups(ServiceId(id), principal.permissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        ).map { it.toResponse() }

    @Operation(operationId = "getServiceMetricsConfig")
    @GetMapping(value = ["/services/{type}/metric/config"])
    fun metricsConfig(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable type: String,
    ): ServiceMetricsConfigResponse {
        val manager =
            serviceManagerRegistry.byType(type)
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        return metricsConfigResponse(manager.metricRanges(), HostMetricCharts.charts + manager.metricCharts())
    }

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
}
