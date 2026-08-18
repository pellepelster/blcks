package de.solidblocks.cloud.backend.admin

import de.solidblocks.cloud.backend.admin.model.AdminCreateProviderRequest
import de.solidblocks.cloud.backend.admin.model.AdminCreateServerTypeRequest
import de.solidblocks.cloud.backend.admin.model.AdminProviderResponse
import de.solidblocks.cloud.backend.admin.model.AdminRegisterRequest
import de.solidblocks.cloud.backend.admin.model.AdminRegisterResponse
import de.solidblocks.cloud.backend.admin.model.AdminServerTypeResponse
import de.solidblocks.cloud.backend.admin.model.AdminTenantResponse
import de.solidblocks.cloud.backend.admin.model.AdminWhoamiResponse
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.backend.register.RegistrationService
import de.solidblocks.cloud.backend.security.SolidblocksAdminPrincipal
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.entities.ProviderName
import de.solidblocks.cloud.model.entities.ServerTypeName
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.providers.ProviderEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servertypes.ServerTypeEntity
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.swagger.v3.oas.annotations.Operation
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

/**
 * Admin-only endpoints, reachable solely with the admin API token
 * (`Authorization: Admin <token>`). Access is restricted to the `ROLE_ADMIN`
 * authority in the security config, so only the admin token - which carries that
 * role - can reach these endpoints; the principal is always a
 * [SolidblocksAdminPrincipal].
 */
@RestController
@RequestMapping("/api/v1/admin")
class AdminController(
    private val registrationService: RegistrationService,
    private val providerService: ProviderService,
    private val serverTypeService: ServerTypeService,
    private val tenantsService: TenantsService,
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
    fun register(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
        @RequestBody request: AdminRegisterRequest,
    ): AdminRegisterResponse {
        val registered = registrationService.registerActive(request.name, request.email, request.password)
        return AdminRegisterResponse(registered.name, registered.email)
    }

    @Operation(operationId = "adminListTenants")
    @GetMapping(value = ["/tenants"], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun listTenants(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
    ): List<AdminTenantResponse> = tenantsService.list(adminPermissions()).map { it.toResponse() }

    /**
     * Removes a tenant and all its data: everything stored outside the database
     * (page data, the Keycloak group with its members) first, then the whole
     * database graph and the scheduled jobs. A cleanup that does not complete
     * fails the request and leaves the tenant in place, so re-running can finish
     * it; on an unknown tenant the name-keyed cleanups still run before the 404,
     * for the same reason.
     */
    @Operation(operationId = "adminDeleteTenant")
    @DeleteMapping(value = ["/tenants/{name}"])
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteTenant(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
        @PathVariable name: String,
    ) {
        if (!tenantsService.delete(TenantName(name))) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND)
        }
    }

    @Operation(operationId = "adminCreateProvider")
    @PostMapping(
        value = ["/providers"],
        consumes = [MediaType.APPLICATION_JSON_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE],
    )
    fun createProvider(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
        @RequestBody request: AdminCreateProviderRequest,
    ): AdminProviderResponse = providerService.create(request.name, request.type, adminPermissions()).toResponse()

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
        providerService.getByName(ProviderName(name), adminPermissions())?.toResponse()
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

    @Operation(operationId = "adminCreateServerType")
    @PostMapping(
        value = ["/server-types"],
        consumes = [MediaType.APPLICATION_JSON_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE],
    )
    fun createServerType(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
        @RequestBody request: AdminCreateServerTypeRequest,
    ): AdminServerTypeResponse =
        try {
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
        } catch (exception: IllegalArgumentException) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, exception.message)
        }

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
        serverTypeService.getByName(ServerTypeName(name), adminPermissions())?.toResponse()
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
}

private fun ProviderEntity.toResponse() = AdminProviderResponse(name = name.name, type = type)

private fun TenantEntity.toResponse() =
    AdminTenantResponse(
        name = name.name,
        resourceId = resourceId.id,
        status = status.status,
        statusTone = status.status.tone,
        health = health.status.name,
    )

private fun ServerTypeEntity.toResponse() =
    AdminServerTypeResponse(
        name = name.name,
        provider = provider.name.name,
        cpus = cpus,
        memory = memory,
        diskSize = diskSize,
        diskType = diskType.literal,
    )
