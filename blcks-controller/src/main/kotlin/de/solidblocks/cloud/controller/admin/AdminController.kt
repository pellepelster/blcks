package de.solidblocks.cloud.controller.admin

import de.solidblocks.base.entities.EntityName
import de.solidblocks.base.entities.ProviderName
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerTypeName
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.domain.DomainService
import de.solidblocks.cloud.backend.domain.model.DomainResponse
import de.solidblocks.cloud.backend.domain.model.toResponse
import de.solidblocks.cloud.backend.model.PagedResponse
import de.solidblocks.cloud.backend.model.Paging
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.model.toPagedResponse
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.backend.security.SolidblocksAdminPrincipal
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.controller.admin.model.AdminCreateProviderRequest
import de.solidblocks.cloud.controller.admin.model.AdminCreateServerTypeRequest
import de.solidblocks.cloud.controller.admin.model.AdminProviderResponse
import de.solidblocks.cloud.controller.admin.model.AdminRegisterRequest
import de.solidblocks.cloud.controller.admin.model.AdminRegisterResponse
import de.solidblocks.cloud.controller.admin.model.AdminServerSshResponse
import de.solidblocks.cloud.controller.admin.model.AdminServerTypeResponse
import de.solidblocks.cloud.controller.admin.model.AdminTenantResponse
import de.solidblocks.cloud.controller.admin.model.AdminWhoamiResponse
import de.solidblocks.cloud.controller.admin.model.toResponse
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.RegistrationService
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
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

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class AdminController(
    private val registrationService: RegistrationService,
    private val providerService: ProviderService,
    private val serverTypeService: ServerTypeService,
    private val tenantService: TenantService,
    private val serverService: ServerService,
    private val domainService: DomainService,
) {
    @Operation(operationId = "adminVerifyDomain")
    @PostMapping(value = ["/admin/tenants/{tenant}/domains/{domain}/verify"], produces = [MediaType.APPLICATION_JSON_VALUE])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "The domain, verified"),
        ApiResponse(
            responseCode = "400",
            description = "Another tenant holds the domain verified",
            content = [
                Content(
                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = Schema(implementation = ValidationErrorResponse::class),
                ),
            ],
        ),
    )
    fun verifyDomain(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
        @PathVariable tenant: String,
        @PathVariable domain: String,
    ): DomainResponse {
        val tenantEntity =
            tenantService.getByName(named(tenant, ::TenantName), adminPermissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        val domainEntity =
            domainService.list(tenantEntity.id, adminPermissions()).firstOrNull { it.name.name == domain.trim().lowercase() }
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        return (
            domainService.verifyAsAdmin(domainEntity.id, adminPermissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        ).toResponse()
    }

    @Operation(operationId = "adminWhoami")
    @GetMapping(value = ["/admin/whoami"], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun whoami(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
    ): AdminWhoamiResponse = AdminWhoamiResponse(principal = "admin")

    @Operation(operationId = "adminRegister")
    @PostMapping(
        value = ["/admin/register"],
        consumes = [MediaType.APPLICATION_JSON_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE],
    )
    @ResponseStatus(HttpStatus.CREATED)
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "Tenant registered"),
        ApiResponse(
            responseCode = "400",
            description = "The name, the email address or the password is not valid",
            content = [
                Content(
                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = Schema(implementation = ValidationErrorResponse::class),
                ),
            ],
        ),
    )
    fun register(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
        @RequestBody request: AdminRegisterRequest,
    ): AdminRegisterResponse {
        val registered = registrationService.registerActive(request.name, request.email, request.password)
        return AdminRegisterResponse(registered.name, registered.email)
    }

    @Operation(operationId = "adminListTenants")
    @GetMapping(value = ["/admin/tenants"], produces = [MediaType.APPLICATION_JSON_VALUE])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "A page of the installation's tenants"),
        ApiResponse(responseCode = "400", description = "A page or page size out of range"),
    )
    fun listTenants(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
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
    ): PagedResponse<AdminTenantResponse> =
        tenantService
            .page(
                permissions = adminPermissions(),
                page = Paging.page(page),
                pageSize = Paging.pageSize(pageSize),
            ).toPagedResponse { it.toResponse() }

    @Operation(operationId = "adminRequestTenantDeletion")
    @DeleteMapping(value = ["/admin/tenants/{name}"], produces = [MediaType.APPLICATION_JSON_VALUE])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Deletion requested"),
        ApiResponse(
            responseCode = "400",
            description = "The tenant cannot be deleted",
            content = [
                Content(
                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = Schema(implementation = ValidationErrorResponse::class),
                ),
            ],
        ),
    )
    fun requestDeletion(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
        @PathVariable name: String,
    ): AdminTenantResponse {
        val tenantName = named(name, ::TenantName)

        return (
            tenantService.requestDeletion(tenantName, adminPermissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        ).toResponse()
    }

    @Operation(operationId = "adminCreateProvider")
    @PostMapping(
        value = ["/admin/providers"],
        consumes = [MediaType.APPLICATION_JSON_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE],
    )
    @ResponseStatus(HttpStatus.CREATED)
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "Provider created"),
        ApiResponse(
            responseCode = "400",
            description = "The name is taken, or the type is not one this installation offers",
            content = [
                Content(
                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = Schema(implementation = ValidationErrorResponse::class),
                ),
            ],
        ),
    )
    fun createProvider(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
        @RequestBody request: AdminCreateProviderRequest,
    ): AdminProviderResponse = providerService.create(request.name, request.type, adminPermissions(), request.description).toResponse()

    @Operation(operationId = "adminListProviders")
    @GetMapping(value = ["/admin/providers"], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun listProviders(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
    ): List<AdminProviderResponse> = providerService.list(adminPermissions()).map { it.toResponse() }

    @Operation(operationId = "adminGetProvider")
    @GetMapping(value = ["/admin/providers/{name}"], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun getProvider(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
        @PathVariable name: String,
    ): AdminProviderResponse =
        providerService.getByName(named(name, ::ProviderName), adminPermissions())?.toResponse()
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

    @Operation(operationId = "adminCreateServerType")
    @PostMapping(
        value = ["/admin/server-types"],
        consumes = [MediaType.APPLICATION_JSON_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE],
    )
    @ResponseStatus(HttpStatus.CREATED)
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "Server type created"),
        ApiResponse(
            responseCode = "400",
            description = "The name is taken, or the shape is not valid",
            content = [
                Content(
                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = Schema(implementation = ValidationErrorResponse::class),
                ),
            ],
        ),
    )
    fun createServerType(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
        @RequestBody request: AdminCreateServerTypeRequest,
    ): AdminServerTypeResponse =
        serverTypeService
            .create(
                name = request.name,
                provider = request.provider,
                cpus = request.cpus,
                memory = request.memory,
                diskSize = request.diskSize,
                diskType = request.diskType,
                permissions = adminPermissions(),
            ).toResponse()

    @Operation(operationId = "adminListServerTypes")
    @GetMapping(value = ["/admin/server-types"], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun listServerTypes(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
    ): List<AdminServerTypeResponse> = serverTypeService.list(adminPermissions()).map { it.toResponse() }

    @Operation(operationId = "adminGetServerType")
    @GetMapping(value = ["/admin/server-types/{name}"], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun getServerType(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
        @PathVariable name: String,
    ): AdminServerTypeResponse =
        serverTypeService.getByName(named(name, ::ServerTypeName), adminPermissions())?.toResponse()
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

    @Operation(operationId = "adminServerSsh")
    @GetMapping(value = ["/admin/servers/{name}/ssh"], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun serverSsh(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
        @PathVariable name: String,
    ): AdminServerSshResponse {
        val server =
            serverService.getByName(named(name, ::ServerName), adminPermissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        val access = serverService.sshAccess(server)

        return AdminServerSshResponse(
            name = server.name.name,
            host = access?.host,
            user = access?.user,
            privateKey = access?.privateKey,
            hostPublicKey = access?.hostPublicKey,
        )
    }

    private fun <T> named(
        name: String,
        build: (String) -> T,
    ): T {
        if (!EntityName.isValid(name)) throw ResponseStatusException(HttpStatus.NOT_FOUND)

        return build(name)
    }
}
