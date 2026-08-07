package de.solidblocks.cloud.backend.pages

import de.solidblocks.cloud.backend.pages.model.PageResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.service.PagesService
import de.solidblocks.cloud.backend.service.ServicesService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.model.status.EntityStatus
import io.swagger.v3.oas.annotations.Operation
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class PagesController(
    private val servicesService: ServicesService,
    private val entityStatusService: EntityStatusService,
) {
    @Operation(operationId = "listPages")
    @GetMapping(value = ["/pages"])
    fun list(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): List<PageResponse> =
        servicesService
            .listByType(
                principal.tenant,
                PagesService.TYPE,
                principal.permissions(),
            ).map {
                PageResponse(
                    id = it.id.uuid.toString(),
                    name = it.name.name,
                    status = entityStatusService.latest(it.id)?.status?.name ?: EntityStatus.unknown.name,
                    health = it.health.status.name,
                )
            }
}
