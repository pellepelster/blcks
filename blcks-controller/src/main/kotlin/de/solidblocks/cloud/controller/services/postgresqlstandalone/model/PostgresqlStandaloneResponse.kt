package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

import de.solidblocks.cloud.controller.service.model.ServiceCapabilitiesResponse
import de.solidblocks.cloud.controller.service.model.ServiceEnvironmentStatusResponse
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.status.StatusTone
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

@Schema(additionalProperties = Schema.AdditionalPropertiesValue.TRUE)
data class PostgresqlStandaloneResponse(
    val id: String,
    val name: String,
    val type: String,
    val status: ServiceStatus,
    val statusTone: StatusTone,
    val health: String,
    val created: Instant,
    val updated: Instant?,
    val version: Int,
    val backupRetentionDays: Int,
    val port: Int,
    val superuser: String,
    val databases: List<PostgresqlDatabaseResponse>,
    val endpoints: List<PostgresqlEndpointResponse>,
    val environmentStatus: List<ServiceEnvironmentStatusResponse>,
    val capabilities: ServiceCapabilitiesResponse,
)

data class PostgresqlEndpointResponse(
    val environmentId: String,
    val environmentName: String,
    val deployment: String,
    val host: String?,
)

data class PostgresqlEndpointCredentialsResponse(
    val environmentId: String,
    val environmentName: String,
    val deployment: String,
    val password: String,
    val databases: List<PostgresqlDatabaseCredentialsResponse>,
)

data class PostgresqlDatabaseResponse(
    val name: String,
    val owner: String,
    val adminUser: String,
    val users: List<PostgresqlDatabaseUserResponse>,
)

data class PostgresqlDatabaseUserResponse(
    val name: String,
    val admin: Boolean,
    val read: Boolean,
    val write: Boolean,
)

data class PostgresqlDatabaseCredentialsResponse(
    val name: String,
    val owner: String,
    val password: String,
    val adminUser: String,
    val adminPassword: String,
    val users: List<PostgresqlDatabaseUserCredentialsResponse>,
)

data class PostgresqlDatabaseUserCredentialsResponse(
    val name: String,
    val password: String,
)

fun ServiceEntity.toResponse(
    version: Int,
    backupRetentionDays: Int,
    port: Int,
    superuser: String,
    databases: List<PostgresqlDatabaseResponse>,
    endpoints: List<PostgresqlEndpointResponse>,
    capabilities: ServiceCapabilitiesResponse,
    environmentStatus: List<ServiceEnvironmentStatusResponse>,
) = PostgresqlStandaloneResponse(
    id = id.uuid.toString(),
    name = name.name,
    type = type,
    status = status.status,
    statusTone = status.status.tone,
    health = health.status.name,
    created = created,
    updated = updated,
    version = version,
    backupRetentionDays = backupRetentionDays,
    port = port,
    superuser = superuser,
    databases = databases,
    endpoints = endpoints,
    capabilities = capabilities,
    environmentStatus = environmentStatus,
)

data class PostgresqlStandaloneListResponse(
    val id: String,
    val name: String,
    val type: String,
    val status: ServiceStatus,
    val statusTone: StatusTone,
    val health: String,
    val created: Instant,
    val updated: Instant?,
    val version: Int,
    val environmentStatus: List<ServiceEnvironmentStatusResponse>,
)

fun ServiceEntity.toListResponse(
    version: Int,
    environmentStatus: List<ServiceEnvironmentStatusResponse>,
) = PostgresqlStandaloneListResponse(
    id = id.uuid.toString(),
    name = name.name,
    type = type,
    status = status.status,
    statusTone = status.status.tone,
    health = health.status.name,
    created = created,
    updated = updated,
    version = version,
    environmentStatus = environmentStatus,
)
