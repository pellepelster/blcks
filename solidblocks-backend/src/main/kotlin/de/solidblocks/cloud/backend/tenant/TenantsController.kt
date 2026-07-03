package de.solidblocks.cloud.backend.tenant

import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.backend.tenant.model.TenantStatusResponse
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.status.EntityStatus
import io.swagger.v3.oas.annotations.Operation
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class TenantsController(
    private val tenantsService: TenantsService,
    private val entityStatusService: EntityStatusService,
) {
    @Operation(operationId = "getTenantStatus")
    @GetMapping(value = ["/tenant/status"])
    fun status(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): TenantStatusResponse {
        val permissions = ResourcePermissions.tenantPermissions(principal.tenantName)
        val tenant =
            tenantsService.getByName(principal.tenantName, permissions)
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        val status = entityStatusService.latest(tenant.id)
        return TenantStatusResponse(
            status = status?.status?.name ?: EntityStatus.unknown.name,
            health = tenant.health.status.name,
            statusTimestamp = status?.timestamp,
            healthTimestamp = tenant.health.timestamp,
        )
    }
}
