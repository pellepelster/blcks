package de.solidblocks.backend.service

import de.solidblocks.backend.security.SolidblocksPrincipal
import de.solidblocks.backend.service.model.ConfigurationOptionContainer
import de.solidblocks.backend.service.model.ConfigurationOptionContainerType
import de.solidblocks.backend.service.model.CreateServiceFromWizardRequest
import de.solidblocks.backend.service.model.CreateServiceRequest
import de.solidblocks.backend.service.model.NumberConfigurationOption
import de.solidblocks.backend.service.model.ServiceConfiguration
import de.solidblocks.backend.service.model.ServiceConfigurationCreateWizard
import de.solidblocks.backend.service.model.ServiceConfigurationEditor
import de.solidblocks.backend.service.model.ServiceConfigurationWizardStep
import de.solidblocks.backend.service.model.ServiceResponse
import de.solidblocks.backend.service.model.TextConfigurationOption
import de.solidblocks.backend.service.model.UpdateServiceRequest
import de.solidblocks.model.entities.ServiceId
import de.solidblocks.model.resources.ResourcePermissions
import de.solidblocks.model.services.ServiceEntity
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class ServiceController(
    private val serviceService: ServiceService,
) {
    @PostMapping(value = ["/services"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun create(
        @AuthenticationPrincipal principal: SolidblocksPrincipal,
        @RequestBody request: CreateServiceRequest,
    ): ServiceResponse =
        serviceService
            .create(principal.tenant, request.name, permissions(principal))
            .toResponse()

    @PostMapping(value = ["/services/wizard"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun createFromWizard(
        @AuthenticationPrincipal principal: SolidblocksPrincipal,
        @RequestBody request: CreateServiceFromWizardRequest,
    ): ServiceResponse =
        serviceService
            .createFromWizard(
                principal.tenant,
                request.type,
                request.name,
                request.configuration,
                permissions(principal),
            ).toResponse()

    @GetMapping(value = ["/services"])
    fun list(
        @AuthenticationPrincipal principal: SolidblocksPrincipal,
    ): List<ServiceResponse> =
        serviceService
            .list(principal.tenant, permissions(principal))
            .map { it.toResponse() }

    @GetMapping(value = ["/services/ui/configuration"])
    fun createWizard(
        @AuthenticationPrincipal principal: SolidblocksPrincipal,
    ): List<ServiceConfiguration> =
        listOf(
            ServiceConfiguration(
                "postgresql",
                ServiceConfigurationCreateWizard(
                    "foo-bar",
                    listOf(
                        ServiceConfigurationWizardStep(
                            "page1",
                            listOf(
                                ConfigurationOptionContainer(
                                    "basic",
                                    ConfigurationOptionContainerType.vertical,
                                    listOf(TextConfigurationOption("name")),
                                ),
                            ),
                        ),
                    ),
                ),
                ServiceConfigurationEditor(
                    "foo-bar",
                    listOf(
                        ConfigurationOptionContainer(
                            "basic",
                            ConfigurationOptionContainerType.vertical,
                            listOf(
                                TextConfigurationOption("name"),
                                NumberConfigurationOption("name"),
                            ),
                        ),
                    ),
                ),
            ),
        )

    @GetMapping(value = ["/services/{id}"])
    fun get(
        @AuthenticationPrincipal principal: SolidblocksPrincipal,
        @PathVariable id: UUID,
    ): ServiceResponse =
        serviceService
            .get(ServiceId(id), permissions(principal))
            ?.toResponse()
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

    @PutMapping(value = ["/services/{id}"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun update(
        @AuthenticationPrincipal principal: SolidblocksPrincipal,
        @PathVariable id: UUID,
        @RequestBody request: UpdateServiceRequest,
    ): ServiceResponse =
        serviceService
            .update(ServiceId(id), request.name, permissions(principal))
            ?.toResponse()
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

    private fun permissions(principal: SolidblocksPrincipal) = ResourcePermissions.tenantPermissions(principal.tenantName)

    private fun ServiceEntity.toResponse() = ServiceResponse(id.uuid.toString(), name.name, type)
}
