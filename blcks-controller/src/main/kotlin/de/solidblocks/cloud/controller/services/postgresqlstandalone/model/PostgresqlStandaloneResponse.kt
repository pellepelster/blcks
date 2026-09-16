package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

import de.solidblocks.cloud.controller.service.model.ServiceCapabilitiesResponse
import de.solidblocks.cloud.controller.service.model.ServiceEnvironmentStatusResponse
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.status.StatusTone
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

/**
 * One service in full: the single-service read, and what create and update answer with. It carries
 * no secret; the passwords come from the credentials endpoint as
 * [PostgresqlEndpointCredentialsResponse]. The list answers with [PostgresqlStandaloneListResponse].
 */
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
    /** The major version the instance runs; chosen on create and fixed afterwards. */
    val version: Int,
    /**
     * How far back a restore may reach, in days. A repository reaches this as its backups
     * accumulate, so a young instance answers for less than it says; see `PgbackrestRetention`.
     */
    val backupRetentionDays: Int,
    /** Where the instance listens on its machine. */
    val port: Int,
    /** The superuser the role creates. Its password is per environment; see [PostgresqlEndpointCredentialsResponse]. */
    val superuser: String,
    /**
     * The databases the instance holds, each owned by a role of the same name. Configuration, so it
     * reads the same wherever it runs; the passwords are per environment, see
     * [PostgresqlEndpointCredentialsResponse].
     */
    val databases: List<PostgresqlDatabaseResponse>,
    /**
     * Where the instance is reached, one entry per environment the service runs in. A list, because
     * several environments are several servers with several addresses. Empty while it runs nowhere.
     */
    val endpoints: List<PostgresqlEndpointResponse>,
    /**
     * What each environment this service runs in reports, by environment name; empty for a service
     * that runs nowhere. The service's own status and health are constant, so a reader is shown
     * this instead. See [ServiceEnvironmentStatusResponse].
     */
    val environmentStatus: List<ServiceEnvironmentStatusResponse>,
    /** What the type of this service can do; see [ServiceCapabilitiesResponse]. */
    val capabilities: ServiceCapabilitiesResponse,
)

/**
 * One environment the instance runs in: the server to reach it at and the deployment running there.
 * The passwords of that cluster come from the credentials endpoint as
 * [PostgresqlEndpointCredentialsResponse].
 */
data class PostgresqlEndpointResponse(
    val environmentId: String,
    val environmentName: String,
    val deployment: String,
    /**
     * The private address of that deployment's machine, where its provider gave it one, else the
     * address the machine reported. Null while there is none yet. See
     * [de.solidblocks.cloud.controller.services.postgresqlstandalone.PostgresqlStandaloneService.reachedAt].
     */
    val host: String?,
)

/**
 * The secrets of the cluster in one environment. Only the credentials endpoint answers with them, so
 * a read of the service decrypts no password.
 *
 * The passwords are per environment rather than on the service, because each environment runs a
 * cluster of its own. That is what keeps a staging password from opening the production instance.
 */
data class PostgresqlEndpointCredentialsResponse(
    val environmentId: String,
    val environmentName: String,
    val deployment: String,
    /** The superuser password of this environment's instance; empty while it has none. */
    val password: String,
    /** The role passwords of this environment's instance, one entry per database. */
    val databases: List<PostgresqlDatabaseCredentialsResponse>,
)

/**
 * One database and the users that may reach it, as the service is configured. The owner role
 * carries the database's own name. The passwords are per environment; see
 * [PostgresqlDatabaseCredentialsResponse].
 */
data class PostgresqlDatabaseResponse(
    val name: String,
    val owner: String,
    /** The admin user blcks creates with the database; what a link hands over. */
    val adminUser: String,
    val users: List<PostgresqlDatabaseUserResponse>,
)

/** One database user and what it may do. Its password is per environment. */
data class PostgresqlDatabaseUserResponse(
    val name: String,
    val admin: Boolean,
    val read: Boolean,
    val write: Boolean,
)

/**
 * The secrets of one database on one environment's instance. A name under two databases is one role
 * of that cluster, so the password is the same in both and different in every other environment.
 */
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

/** The endpoints are read by the caller: they belong to whatever is deployed right now. */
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

/**
 * One row of the postgresql-standalone list: what the list shows and nothing more. The endpoints of
 * a service are only on [PostgresqlStandaloneResponse], the single-service read.
 */
data class PostgresqlStandaloneListResponse(
    val id: String,
    val name: String,
    val type: String,
    val status: ServiceStatus,
    val statusTone: StatusTone,
    val health: String,
    val created: Instant,
    val updated: Instant?,
    /** See [PostgresqlStandaloneResponse.version]. */
    val version: Int,
    /** See [PostgresqlStandaloneResponse.environmentStatus]. */
    val environmentStatus: List<ServiceEnvironmentStatusResponse>,
)

/** The version and the environment status are read by the caller; the latter once for the whole list. */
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
