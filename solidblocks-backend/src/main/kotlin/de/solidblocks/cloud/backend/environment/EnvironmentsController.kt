package de.solidblocks.cloud.backend.environment

import de.solidblocks.cloud.backend.environment.model.EnvironmentResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import io.swagger.v3.oas.annotations.Operation
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class EnvironmentsController(
    private val environmentService: EnvironmentService,
) {
    @Operation(operationId = "listEnvironments")
    @GetMapping(value = ["/environments"])
    fun list(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): List<EnvironmentResponse> = environmentService.list(principal.tenant, permissions(principal)).map { it.toResponse() }

    private fun permissions(principal: SolidblocksJwtPrincipal) = ResourcePermissions.tenantPermissions(principal.tenantName)

    private fun EnvironmentEntity.toResponse() =
        EnvironmentResponse(
            id = id.uuid.toString(),
            resourceId = resourceId.id,
            name = name.name,
            publicDefault = publicDefault,
        )
}
