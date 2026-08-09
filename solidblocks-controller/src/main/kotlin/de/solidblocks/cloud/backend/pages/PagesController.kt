package de.solidblocks.cloud.backend.pages

import de.solidblocks.cloud.backend.caddy.CaddyProxyManager
import de.solidblocks.cloud.backend.pages.model.PageResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.service.PagesService
import de.solidblocks.cloud.backend.service.ServicesService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.status.EntityStatus
import io.swagger.v3.oas.annotations.Operation
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class PagesController(
    private val servicesService: ServicesService,
    private val entityStatusService: EntityStatusService,
    private val caddyProxyManager: CaddyProxyManager,
    private val pagesService: PagesService,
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
            ).map { toResponse(it, principal.tenantName.name) }

    @Operation(operationId = "getPage")
    @GetMapping(value = ["/pages/{id}"])
    fun get(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): PageResponse {
        val page =
            servicesService.get(ServiceId(id), principal.permissions())?.takeIf { it.type == PagesService.TYPE }
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        return toResponse(page, principal.tenantName.name)
    }

    private fun toResponse(
        page: ServiceEntity,
        tenantName: String,
    ): PageResponse {
        val credentials =
            pagesService.credentials(page.id)
                ?: throw IllegalStateException("page ${page.id.uuid} has no s3 credentials")

        return PageResponse(
            id = page.id.uuid.toString(),
            name = page.name.name,
            status = entityStatusService.latest(page.id)?.status?.name ?: EntityStatus.unknown.name,
            health = page.health.status.name,
            bucket = PagesService.bucket(tenantName, page.name.name),
            s3Endpoint = caddyProxyManager.s3Endpoint,
            accessKey = credentials.accessKey,
            secretKey = credentials.secretKey,
            url = "http://${caddyProxyManager.pageHost(tenantName, page.name.name)}",
        )
    }
}
