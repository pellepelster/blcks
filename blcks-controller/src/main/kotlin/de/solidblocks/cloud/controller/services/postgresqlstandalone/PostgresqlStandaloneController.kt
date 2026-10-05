package de.solidblocks.cloud.controller.services.postgresqlstandalone

import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.model.PagedResponse
import de.solidblocks.cloud.backend.model.Paging
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.model.toPagedResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.service.ServiceEnvironmentStatusService
import de.solidblocks.cloud.controller.service.ServiceManagerRegistry
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.services.postgresqlstandalone.PostgresqlStandaloneService
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.CreatePostgresqlStandaloneRequest
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PgbackrestReadResult
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlBackupResponse
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlBackupsResponse
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlDatabaseConfiguration
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlDatabaseCredentialsResponse
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlDatabaseResponse
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlDatabaseUserConfiguration
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlDatabaseUserCredentialsResponse
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlDatabaseUserResponse
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlEndpointCredentialsResponse
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlEndpointResponse
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneListResponse
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneResponse
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlStandaloneServiceConfig
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.UpdatePostgresqlStandaloneRequest
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.backupsNewestFirst
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.toBackupsResponse
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.toListResponse
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.toResponse
import de.solidblocks.cloud.model.Page
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.services.ServiceEntity
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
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
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.util.UUID
import de.solidblocks.cloud.controller.service.model.toResponse as capabilitiesToResponse

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class PostgresqlStandaloneController(
    private val serviceService: ServiceService,
    private val serviceManagerRegistry: ServiceManagerRegistry,
    private val postgresqlStandaloneService: PostgresqlStandaloneService,
    private val pgbackrestInfo: PgbackrestInfo,
    private val deploymentService: DeploymentService,
    private val serverService: ServerService,
    private val environmentStatusService: ServiceEnvironmentStatusService,
    private val entityStatusService: EntityStatusService,
) {
    @Operation(operationId = "listPostgresqlStandaloneServices")
    @GetMapping(value = ["/services/postgresql-standalone"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "A page of the tenant's PostgreSQL services"),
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
    ): PagedResponse<PostgresqlStandaloneListResponse> {
        val permissions = principal.permissions()
        val environments = environmentStatusService.forTenant(principal.tenant, permissions)

        return serviceService
            .page(
                tenant = principal.tenant,
                permissions = permissions,
                page = Paging.page(page),
                pageSize = Paging.pageSize(pageSize),
                type = PostgresqlStandaloneService.TYPE,
            ).toPagedResponse {
                it.toListResponse(
                    version = PostgresqlStandaloneServiceConfig.from(serviceService.getConfiguration(it.id, permissions).orEmpty()).version,
                    environmentStatus = environments[it.id.uuid.toString()].orEmpty(),
                )
            }
    }

    @Operation(operationId = "getPostgresqlStandaloneService")
    @GetMapping(value = ["/services/postgresql-standalone/{id}"])
    fun get(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @RequestParam(required = false) version: Int? = null,
    ): PostgresqlStandaloneResponse {
        val permissions = principal.permissions()
        val service =
            serviceService.get(ServiceId(id), permissions)?.takeIf { it.type == PostgresqlStandaloneService.TYPE }
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        val configuration =
            serviceService.getConfiguration(service.id, permissions, version)
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        return service.response(configuration, permissions)
    }

    @Operation(operationId = "getPostgresqlStandaloneCredentials")
    @GetMapping(value = ["/services/postgresql-standalone/{id}/credentials"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "The passwords of the service, per environment"),
        ApiResponse(responseCode = "404", description = "No such service"),
    )
    fun credentials(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @RequestParam(required = false) environment: UUID? = null,
    ): List<PostgresqlEndpointCredentialsResponse> {
        val permissions = principal.permissions()
        val service =
            serviceService.get(ServiceId(id), permissions)?.takeIf { it.type == PostgresqlStandaloneService.TYPE }
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        val config = PostgresqlStandaloneServiceConfig.from(serviceService.getConfiguration(service.id, permissions).orEmpty())

        return deploymentService
            .listActive(service.id, permissions)
            .filter { environment == null || it.environment.id.uuid == environment }
            .map { deployment ->
                fun rolePassword(role: String) = postgresqlStandaloneService.rolePassword(deployment, role).orEmpty()

                PostgresqlEndpointCredentialsResponse(
                    environmentId =
                        deployment.environment.id.uuid
                            .toString(),
                    environmentName = deployment.environment.name.name,
                    deployment = deployment.id.uuid.toString(),
                    password = postgresqlStandaloneService.password(deployment).orEmpty(),
                    databases =
                        config.databases.map { database ->
                            val admin = PostgresqlStandaloneServiceConfig.adminUser(database.name)

                            PostgresqlDatabaseCredentialsResponse(
                                database.name,
                                database.name,
                                rolePassword(database.name),
                                admin,
                                rolePassword(admin),
                                database.users.map {
                                    PostgresqlDatabaseUserCredentialsResponse(it.name, rolePassword(it.name))
                                },
                            )
                        },
                )
            }.sortedBy { it.environmentName }
    }

    @Operation(operationId = "listPostgresqlStandaloneBackups")
    @GetMapping(value = ["/services/postgresql-standalone/{id}/backups"])
    fun backups(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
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
    ): PagedResponse<PostgresqlBackupsResponse> {
        val permissions = principal.permissions()
        val service =
            serviceService.get(ServiceId(id), permissions)?.takeIf { it.type == PostgresqlStandaloneService.TYPE }
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        val deployments = deploymentService.listActiveByEnvironmentName(service.id, permissions)

        val recoveryWindowDays =
            PostgresqlStandaloneServiceConfig
                .from(serviceService.getConfiguration(service.id, permissions).orEmpty())
                .backupRetentionDays

        return Page
            .of(deployments, Paging.page(page), Paging.pageSize(pageSize))
            .toPagedResponse { deployment ->
                pgbackrestInfo.read(deployment).toBackupsResponse(
                    environmentId =
                        deployment.environment.id.uuid
                            .toString(),
                    environmentName = deployment.environment.name.name,
                    deployment = deployment.id.uuid.toString(),
                    stanza = PgbackrestInfo.stanza(deployment),
                    recoveryWindowDays = recoveryWindowDays,
                    firstRolloutComplete = entityStatusService.wasEver(deployment, DeploymentStatus.idle),
                )
            }
    }

    @Operation(operationId = "listPostgresqlStandaloneEnvironmentBackups")
    @GetMapping(value = ["/services/postgresql-standalone/{id}/backups/{environmentId}"])
    fun environmentBackups(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @PathVariable environmentId: UUID,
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
    ): PagedResponse<PostgresqlBackupResponse> {
        val deployment = backupsDeployment(principal, id, environmentId)
        val read = pgbackrestInfo.read(deployment)

        val backups =
            (read as? PgbackrestReadResult.Repository)?.stanza?.backupsNewestFirst().orEmpty()

        return Page.of(backups, Paging.page(page), Paging.pageSize(pageSize)).toPagedResponse { it }
    }

    @Operation(operationId = "refreshPostgresqlStandaloneEnvironmentBackups")
    @PostMapping(value = ["/services/postgresql-standalone/{id}/backups/{environmentId}/refresh"])
    fun refreshEnvironmentBackups(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @PathVariable environmentId: UUID,
    ): PostgresqlBackupsResponse {
        val permissions = principal.permissions()
        val deployment = backupsDeployment(principal, id, environmentId)

        pgbackrestInfo.forget(deployment)

        val recoveryWindowDays =
            PostgresqlStandaloneServiceConfig
                .from(serviceService.getConfiguration(ServiceId(id), permissions).orEmpty())
                .backupRetentionDays

        return pgbackrestInfo.read(deployment).toBackupsResponse(
            environmentId =
                deployment.environment.id.uuid
                    .toString(),
            environmentName = deployment.environment.name.name,
            deployment = deployment.id.uuid.toString(),
            stanza = PgbackrestInfo.stanza(deployment),
            recoveryWindowDays = recoveryWindowDays,
            firstRolloutComplete = entityStatusService.wasEver(deployment, DeploymentStatus.idle),
        )
    }

    private fun backupsDeployment(
        principal: SolidblocksJwtPrincipal,
        id: UUID,
        environmentId: UUID,
    ): DeploymentEntity {
        val permissions = principal.permissions()
        val service =
            serviceService.get(ServiceId(id), permissions)?.takeIf { it.type == PostgresqlStandaloneService.TYPE }
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        return deploymentService
            .listActiveByEnvironmentName(service.id, permissions)
            .firstOrNull { it.environment.id.uuid == environmentId }
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
    }

    @Operation(operationId = "createPostgresqlStandaloneService")
    @PostMapping(value = ["/services/postgresql-standalone"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    @ResponseStatus(HttpStatus.CREATED)
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "PostgreSQL service created"),
        ApiResponse(
            responseCode = "400",
            description = "Name or version validation failed",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun create(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @RequestBody request: CreatePostgresqlStandaloneRequest,
    ): PostgresqlStandaloneResponse {
        val configuration =
            request.version?.let { mapOf(PostgresqlStandaloneServiceConfig.VERSION to "$it") } ?: emptyMap()

        return serviceService
            .create(principal.tenant, PostgresqlStandaloneService.TYPE, request.name, configuration, principal.permissions())
            .withConfiguration(principal.permissions())
    }

    @Operation(operationId = "updatePostgresqlStandaloneService")
    @PutMapping(value = ["/services/postgresql-standalone/{id}"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "PostgreSQL service updated"),
        ApiResponse(
            responseCode = "400",
            description = "Configuration validation failed",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun update(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @RequestBody request: UpdatePostgresqlStandaloneRequest,
    ): PostgresqlStandaloneResponse {
        val permissions = principal.permissions()
        serviceService.get(ServiceId(id), permissions)?.takeIf { it.type == PostgresqlStandaloneService.TYPE }
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        val configuration =
            buildMap<String, Any> {
                request.databases?.let { databases ->
                    put(
                        PostgresqlStandaloneServiceConfig.DATABASES,
                        PostgresqlStandaloneServiceConfig.databaseAttributes(
                            databases.map { database ->
                                PostgresqlDatabaseConfiguration(
                                    database.name,
                                    database.users.map { PostgresqlDatabaseUserConfiguration(it.name, it.admin, it.read, it.write) },
                                )
                            },
                        ),
                    )
                }

                request.backupRetentionDays?.let {
                    put(PostgresqlStandaloneServiceConfig.BACKUP_RETENTION_DAYS, "$it")
                }
            }

        val updated =
            serviceService.update(ServiceId(id), configuration, permissions)
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        return updated.withConfiguration(permissions)
    }

    private fun ServiceEntity.withConfiguration(permissions: ResourcePermissions): PostgresqlStandaloneResponse =
        response(serviceService.getConfiguration(id, permissions).orEmpty(), permissions)

    private fun ServiceEntity.response(
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ): PostgresqlStandaloneResponse {
        val deployments = deploymentService.listActive(id, permissions)

        val config = PostgresqlStandaloneServiceConfig.from(configuration)

        return toResponse(
            version = config.version,
            backupRetentionDays = config.backupRetentionDays,
            port = PostgresqlStandaloneService.PORT,
            superuser = PostgresqlStandaloneService.SUPERUSER,
            databases =
                config.databases.map { database ->
                    PostgresqlDatabaseResponse(
                        database.name,
                        database.name,
                        PostgresqlStandaloneServiceConfig.adminUser(database.name),
                        database.users.map { PostgresqlDatabaseUserResponse(it.name, it.admin, it.read, it.write) },
                    )
                },
            endpoints =
                deployments
                    .map { deployment ->
                        PostgresqlEndpointResponse(
                            environmentId =
                                deployment.environment.id.uuid
                                    .toString(),
                            environmentName = deployment.environment.name.name,
                            deployment = deployment.id.uuid.toString(),
                            host =
                                deployment.server?.let {
                                    serverService.get(it.id, permissions)?.server?.let(PostgresqlStandaloneService::reachedAt)
                                },
                        )
                    }.sortedBy { it.environmentName },
            capabilities = serviceManagerRegistry.capabilities(type).capabilitiesToResponse(),
            environmentStatus = environmentStatusService.forService(id, permissions),
        )
    }
}
