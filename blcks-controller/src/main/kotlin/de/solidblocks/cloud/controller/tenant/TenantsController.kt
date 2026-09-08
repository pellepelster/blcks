package de.solidblocks.cloud.controller.tenant

import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.tenant.model.TenantStatusResponse
import de.solidblocks.cloud.model.tenants.TenantStatus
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
    private val tenantService: TenantService,
    private val entityStatusService: EntityStatusService,
) {
    @Operation(operationId = "getTenantStatus")
    @GetMapping(value = ["/tenant/status"])
    fun status(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): TenantStatusResponse {
        val permissions = principal.permissions()
        val tenant =
            tenantService.getByName(principal.tenantName, permissions)
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        val status = entityStatusService.latest(tenant)
        return TenantStatusResponse(
            status = status?.status ?: TenantStatus.unknown,
            statusTone = (status?.status ?: TenantStatus.unknown).tone,
            health = tenant.health.status.name,
            statusTimestamp = status?.timestamp,
            healthTimestamp = tenant.health.timestamp,
        )
    }
}
