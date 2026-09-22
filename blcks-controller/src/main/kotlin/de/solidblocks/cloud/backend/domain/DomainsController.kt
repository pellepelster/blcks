package de.solidblocks.cloud.backend.domain

import de.solidblocks.base.SolidblocksAddressesConfiguration
import de.solidblocks.base.entities.DomainId
import de.solidblocks.cloud.backend.dns.DnsValidator
import de.solidblocks.cloud.backend.domain.model.CreateDomainRequest
import de.solidblocks.cloud.backend.domain.model.DomainResponse
import de.solidblocks.cloud.backend.domain.model.DomainVerifyResponse
import de.solidblocks.cloud.backend.domain.model.toResponse
import de.solidblocks.cloud.backend.model.PagedResponse
import de.solidblocks.cloud.backend.model.Paging
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.model.toPagedResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.model.domains.DomainEntity
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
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
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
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
    @ResponseStatus(HttpStatus.CREATED)
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "Domain created"),
        ApiResponse(
            responseCode = "400",
            description = "Name is not a valid domain, is already registered, or is below the platform's root domain",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun create(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @RequestBody request: CreateDomainRequest,
    ): DomainResponse = domainService.create(principal.tenant, request.name, principal.permissions()).toResponse()

    @Operation(operationId = "listDomains")
    @GetMapping(value = ["/domains"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "A page of the tenant's domains"),
        ApiResponse(responseCode = "400", description = "A page or page size out of range"),
    )
    fun list(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @Parameter(
            description = "The 0-based page to read; the first page when left out.",
            schema = Schema(type = "integer", format = "int32", minimum = "0", defaultValue = "0"),
        )
        @RequestParam(required = false) page: Int? = null,
        @Parameter(
            description = "How many entries the page holds; at most 200, and 50 when left out.",
            schema = Schema(type = "integer", format = "int32", minimum = "1", maximum = "200", defaultValue = "50"),
        )
        @RequestParam(required = false) pageSize: Int? = null,
    ): PagedResponse<DomainResponse> =
        domainService
            .page(
                tenant = principal.tenant,
                permissions = principal.permissions(),
                page = Paging.page(page),
                pageSize = Paging.pageSize(pageSize),
            ).toPagedResponse { it.toResponse() }

    @Operation(operationId = "getDomain")
    @GetMapping(value = ["/domains/{id}"])
    fun get(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): DomainResponse =
        domainService.get(DomainId(id), principal.permissions())?.toResponse()
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

    /**
     * Deletes the domain, which gives its name back to every tenant. A domain a service still
     * serves is refused as a validation error naming that service; taking the domain off the
     * service goes first.
     */
    @Operation(operationId = "deleteDomain")
    @DeleteMapping(value = ["/domains/{id}"])
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @ApiResponses(
        ApiResponse(responseCode = "204", description = "Domain deleted"),
        ApiResponse(
            responseCode = "400",
            description = "A service still serves the domain",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun delete(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ) {
        if (!domainService.delete(DomainId(id), principal.permissions())) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND)
        }
    }

    /**
     * The records the domain needs and where each stands, read live. Informational: nothing is
     * changed by this read, and the domain stays pending until [verify] finds the TXT record.
     */
    @Operation(operationId = "getDomainVerification")
    @GetMapping(value = ["/domains/{id}/verify"])
    fun verification(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): DomainVerifyResponse {
        val domain =
            domainService.get(DomainId(id), principal.permissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        return verification(domain)
    }

    /**
     * Looks the verification TXT record up and, when it carries the domain's token, marks the
     * domain verified. Answers the same records as the read, with the state after the attempt.
     */
    @Operation(operationId = "verifyDomain")
    @PostMapping(value = ["/domains/{id}/verify"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "The records of the domain, and whether it is verified now"),
        ApiResponse(
            responseCode = "400",
            description = "Another account holds the domain verified",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun verify(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): DomainVerifyResponse {
        val domain =
            domainService.verify(DomainId(id), principal.permissions(), dnsValidator::hasTxt)
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        return verification(domain)
    }

    /** The TXT record first, because it is the one the tenant has to set before anything is served. */
    private fun verification(domain: DomainEntity): DomainVerifyResponse {
        val txt = dnsValidator.checkTxt(DomainVerification.recordName(domain), DomainVerification.recordValue(domain))
        val addresses =
            dnsValidator.check(
                domain.name.name,
                addressesConfiguration.effectiveIpAddressesV4,
                addressesConfiguration.effectiveIpAddressesV6,
            )

        return DomainVerifyResponse(
            verified = domain.verified,
            entries = (listOf(txt) + addresses).map { it.toResponse() },
        )
    }
}
