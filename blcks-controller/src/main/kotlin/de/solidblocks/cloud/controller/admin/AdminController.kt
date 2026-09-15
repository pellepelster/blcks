package de.solidblocks.cloud.controller.admin

import de.solidblocks.base.entities.EntityName
import de.solidblocks.base.entities.ProviderName
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerTypeName
import de.solidblocks.base.entities.TenantName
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

/**
 * Admin-only endpoints, reachable with the admin API token (`Authorization: Admin <token>`) alone.
 * The security config restricts them to the `ROLE_ADMIN` authority, which only that token carries,
 * so the principal is always a [SolidblocksAdminPrincipal].
 */
@RestController
@RequestMapping("/api/v1/admin")
class AdminController(
    private val registrationService: RegistrationService,
    private val providerService: ProviderService,
    private val serverTypeService: ServerTypeService,
    private val tenantService: TenantService,
    private val serverService: ServerService,
) {
    @Operation(operationId = "adminWhoami")
    @GetMapping(value = ["/whoami"], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun whoami(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
    ): AdminWhoamiResponse = AdminWhoamiResponse(principal = "admin")

    /**
     * Registers a tenant and its initial user with a ready-to-use password,
     * skipping the public registration's email/password activation flow.
     */
    @Operation(operationId = "adminRegister")
    @PostMapping(
        value = ["/register"],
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
    @GetMapping(value = ["/tenants"], produces = [MediaType.APPLICATION_JSON_VALUE])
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

    /**
     * Records the delete request of a tenant and answers at once. The tenant's destroy job then
     * removes what the tenant provisioned, family by family in delete order, and wipes the tenant
     * when nothing is left. Asking twice is not an error; the request stands.
     *
     * This is the only way a tenant is removed. Nothing here removes rows, so a tenant never loses
     * the rows that find what it provisioned.
     */
    @Operation(operationId = "adminDeleteTenant")
    @DeleteMapping(value = ["/tenants/{name}"])
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @ApiResponses(
        ApiResponse(responseCode = "204", description = "Tenant deletion requested"),
        // Declared so this operation offers a json response at all: an endpoint whose every
        // response is empty is generated with the any-media type alone, and a client then reads a
        // refusal as bytes it can get no message out of. `ApiExceptionHandler` answers the
        // validation errors of every route with this body. The media type is spelled out because
        // this controller, unlike the tenant-facing ones, sets no `produces` on the class.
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
    fun deleteTenant(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
        @PathVariable name: String,
    ) {
        val tenantName = named(name, ::TenantName)

        if (tenantService.requestDeletion(tenantName, adminPermissions()) == null) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND)
        }
    }

    @Operation(operationId = "adminCreateProvider")
    @PostMapping(
        value = ["/providers"],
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
    @GetMapping(value = ["/providers"], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun listProviders(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
    ): List<AdminProviderResponse> = providerService.list(adminPermissions()).map { it.toResponse() }

    @Operation(operationId = "adminGetProvider")
    @GetMapping(value = ["/providers/{name}"], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun getProvider(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
        @PathVariable name: String,
    ): AdminProviderResponse =
        providerService.getByName(named(name, ::ProviderName), adminPermissions())?.toResponse()
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

    @Operation(operationId = "adminCreateServerType")
    @PostMapping(
        value = ["/server-types"],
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
    @GetMapping(value = ["/server-types"], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun listServerTypes(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
    ): List<AdminServerTypeResponse> = serverTypeService.list(adminPermissions()).map { it.toResponse() }

    @Operation(operationId = "adminGetServerType")
    @GetMapping(value = ["/server-types/{name}"], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun getServerType(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
        @PathVariable name: String,
    ): AdminServerTypeResponse =
        serverTypeService.getByName(named(name, ::ServerTypeName), adminPermissions())?.toResponse()
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

    /**
     * Hands out the server's private key: this is the admin token's business, the one place a
     * human at a terminal is trusted with what opens every machine.
     */
    @Operation(operationId = "adminServerSsh")
    @GetMapping(value = ["/servers/{name}/ssh"], produces = [MediaType.APPLICATION_JSON_VALUE])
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

    /**
     * [name] as the entity name [build] makes, or a 404. These endpoints take the name out of the
     * path, and a name the model would refuse is one nothing is stored under.
     */
    private fun <T> named(
        name: String,
        build: (String) -> T,
    ): T {
        if (!EntityName.isValid(name)) throw ResponseStatusException(HttpStatus.NOT_FOUND)

        return build(name)
    }
}
