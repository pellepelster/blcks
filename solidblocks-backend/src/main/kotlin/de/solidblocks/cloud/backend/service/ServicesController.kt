package de.solidblocks.cloud.backend.service

import de.solidblocks.cloud.backend.error.ErrorMessage
import de.solidblocks.cloud.backend.error.ValidationErrorsException
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.service.model.CreateServiceRequest
import de.solidblocks.cloud.backend.service.model.LinkVariableResponse
import de.solidblocks.cloud.backend.service.model.LinkVariableSelectionResponse
import de.solidblocks.cloud.backend.service.model.LinkableServiceResponse
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.backend.service.model.ServiceLinkRequest
import de.solidblocks.cloud.backend.service.model.ServiceReferenceResponse
import de.solidblocks.cloud.backend.service.model.ServiceResponse
import de.solidblocks.cloud.backend.service.model.ServiceStatusResponse
import de.solidblocks.cloud.backend.service.model.ServiceVersionResponse
import de.solidblocks.cloud.backend.service.model.UpdateServiceRequest
import de.solidblocks.cloud.backend.service.model.ValidateWizardStepRequest
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServiceLink
import de.solidblocks.cloud.model.services.ServiceLinkEntity
import de.solidblocks.cloud.model.services.ServiceLinkVariable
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
import org.springframework.web.bind.annotation.RequestParam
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
    @PostMapping(value = ["/services"], consumes = [MediaType.APPLICATION_JSON_VALUE])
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
                request.links.toServiceLinks(),
                permissions(principal),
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
    ): List<ServiceResponse> = servicesService.list(principal.tenant, permissions(principal)).map { it.toResponse() }

    @GetMapping(value = ["/services/ui/configuration"])
    fun uiConfigurations(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): List<ServiceFrontendConfiguration> = serviceManagerRegistry.frontendConfigurations()

    @GetMapping(value = ["/services/types/{type}/links"])
    fun linkableServices(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable type: String,
    ): List<LinkableServiceResponse> =
        servicesService
            .linkableServices(principal.tenant, type, permissions(principal))
            .map { LinkableServiceResponse(it.id.uuid.toString(), it.name.name, it.type) }

    /**
     * The variables a producer of [type] exposes to a consumer of type [from] — the available
     * name choices when editing the variables imported by a link from a [from] service to a [type]
     * service.
     */
    @GetMapping(value = ["/services/types/{type}/link-variables"])
    fun linkVariables(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable type: String,
        @RequestParam from: String,
    ): List<LinkVariableResponse> =
        serviceManagerRegistry
            .byType(type)
            ?.linkVariables(from)
            ?.map { LinkVariableResponse(it.name, it.description) }
            .orEmpty()

    @GetMapping(value = ["/services/{id}"])
    fun get(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): ServiceResponse {
        val permissions = permissions(principal)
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
        val permissions = permissions(principal)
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
            servicesService.listConfigurationVersions(ServiceId(id), permissions(principal))
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        ).map { ServiceVersionResponse(it.version, it.timestamp) }

    @PutMapping(value = ["/services/{id}"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun update(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @RequestBody request: UpdateServiceRequest,
    ): ServiceResponse {
        val permissions = permissions(principal)
        val service =
            servicesService.update(ServiceId(id), request.name, request.configuration, request.links?.toServiceLinks(), permissions)
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        return service.toResponse(servicesService.getConfiguration(ServiceId(id), permissions) ?: emptyMap())
    }

    @DeleteMapping(value = ["/services/{id}"])
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @ApiResponses(
        ApiResponse(responseCode = "204", description = "Service deleted"),
        ApiResponse(
            responseCode = "400",
            description = "Service is still linked by another service",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun delete(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ) {
        if (!servicesService.delete(ServiceId(id), permissions(principal))) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND)
        }
    }

    private fun permissions(principal: SolidblocksJwtPrincipal) = ResourcePermissions.tenantPermissions(principal.tenantName)

    private fun List<ServiceLinkRequest>.toServiceLinks(): List<ServiceLink> =
        map { link ->
            ServiceLink(
                link.service.toServiceId(),
                link.variables.map { ServiceLinkVariable(it.name, it.alias) },
            )
        }

    private fun String.toServiceId(): ServiceId =
        try {
            ServiceId(UUID.fromString(this))
        } catch (_: IllegalArgumentException) {
            throw ValidationErrorsException(
                listOf(ErrorMessage("UNKNOWN_LINK", "links", "linked service '$this' is not a valid id")),
            )
        }

    private fun ServiceEntity.toResponse(configuration: Map<String, Any> = emptyMap()) =
        ServiceResponse(id.uuid.toString(), name.name, type, links.map { it.toReferenceResponse() })
            .apply { this.configuration.putAll(configuration) }

    private fun ServiceLinkEntity.toReferenceResponse() =
        ServiceReferenceResponse(
            id.uuid.toString(),
            name.name,
            type,
            resourceId.id,
            variables.map { LinkVariableSelectionResponse(it.name, it.alias) },
        )
}
