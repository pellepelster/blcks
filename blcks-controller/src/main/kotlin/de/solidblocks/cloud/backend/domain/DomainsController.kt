package de.solidblocks.cloud.backend.domain

import de.solidblocks.base.SolidblocksAddressesConfiguration
import de.solidblocks.base.entities.DomainId
import de.solidblocks.cloud.backend.dns.DnsCheckStatus
import de.solidblocks.cloud.backend.dns.DnsRecordCheck
import de.solidblocks.cloud.backend.dns.DnsRecordType
import de.solidblocks.cloud.backend.dns.DnsValidator
import de.solidblocks.cloud.backend.domain.model.CreateDomainRequest
import de.solidblocks.cloud.backend.domain.model.DnsEntryHealth
import de.solidblocks.cloud.backend.domain.model.DnsEntryResponse
import de.solidblocks.cloud.backend.domain.model.DnsEntryType
import de.solidblocks.cloud.backend.domain.model.DomainResponse
import de.solidblocks.cloud.backend.domain.model.DomainVerifyResponse
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.model.domains.DomainEntity
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class DomainsController(
    private val domainService: DomainService,
    private val addressesConfiguration: SolidblocksAddressesConfiguration,
    private val dnsValidator: DnsValidator,
) {
    @Operation(operationId = "createDomain")
    @PostMapping(value = ["/domains"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Domain created"),
        ApiResponse(
            responseCode = "400",
            description = "Name is not a valid domain or already registered",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun create(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @RequestBody request: CreateDomainRequest,
    ): DomainResponse = domainService.create(principal.tenant, request.name, principal.permissions()).toResponse()

    @Operation(operationId = "listDomains")
    @GetMapping(value = ["/domains"])
    fun list(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): List<DomainResponse> = domainService.list(principal.tenant, principal.permissions()).map { it.toResponse() }

    @Operation(operationId = "getDomain")
    @GetMapping(value = ["/domains/{id}"])
    fun get(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): DomainResponse =
        domainService.get(DomainId(id), principal.permissions())?.toResponse()
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

    @Operation(operationId = "getDomainVerification")
    @GetMapping(value = ["/domains/{id}/verify"])
    fun verify(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): DomainVerifyResponse {
        val domain =
            domainService.get(DomainId(id), principal.permissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        val checks =
            dnsValidator.check(
                domain.name.name,
                addressesConfiguration.effectiveIpAddressesV4,
                addressesConfiguration.effectiveIpAddressesV6,
            )

        return DomainVerifyResponse(entries = checks.map { it.toResponse() })
    }

    private fun DnsRecordCheck.toResponse() =
        DnsEntryResponse(
            type =
                when (type) {
                    DnsRecordType.A -> DnsEntryType.A
                    DnsRecordType.AAAA -> DnsEntryType.AAAA
                },
            expectedValue = expectedValue,
            health =
                when (status) {
                    DnsCheckStatus.OK -> DnsEntryHealth.OK
                    DnsCheckStatus.MISSING -> DnsEntryHealth.MISSING
                    DnsCheckStatus.MISMATCH -> DnsEntryHealth.MISMATCH
                },
            actualValues = actualValues,
        )

    private fun DomainEntity.toResponse() =
        DomainResponse(
            id = id.uuid.toString(),
            name = name.name,
            status = status.status,
            statusTone = status.status.tone,
            health = health.status.name,
            created = created,
            updated = updated,
        )
}
