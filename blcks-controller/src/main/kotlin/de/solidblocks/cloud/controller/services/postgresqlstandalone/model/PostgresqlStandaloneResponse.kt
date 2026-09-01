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
    /** The major version the instance runs; chosen on create and fixed afterwards. */
    val version: Int,
    /** Where the instance listens on its machine. */
    val port: Int,
    /** The superuser the role creates, and its password. */
    val superuser: String,
    val password: String,
    /** The databases the instance holds, each owned by a role of the same name. */
    val databases: List<PostgresqlDatabaseResponse>,
    /**
     * Where the instance is reached, one entry per environment the service runs in. A service can
     * run in several at once, and those are different machines with different addresses - so this
     * is a list rather than the one address a reader would have to guess the origin of. Empty
     * while the service is deployed nowhere.
     */
    val connections: List<PostgresqlConnectionResponse>,
    /**
     * What each environment this service runs in reports, by environment name; empty for a service
     * that runs nowhere. The service's own status and health are a constant - the jobs behind them
     * answer `ok` and `healthy` for every service whatever runs - so this is what a reader is shown
     * instead. See [ServiceEnvironmentStatusResponse].
     */
    val environmentStatus: List<ServiceEnvironmentStatusResponse>,
    /** What the type of this service can do; see [ServiceCapabilitiesResponse]. */
    val capabilities: ServiceCapabilitiesResponse,
)

/**
 * One environment the instance runs in: the machine to reach it at, and the deployment that is
 * running there. Everything else a client needs - the port, the superuser, its password - belongs
 * to the service and is the same wherever it runs.
 */
data class PostgresqlConnectionResponse(
    val environmentId: String,
    val environmentName: String,
    val deployment: String,
    /** Null while the machine of that deployment has not reported its address back yet. */
    val host: String?,
)

/**
 * One database, the credentials a client connects to it with, and the users that may reach it.
 * The owner role carries the database's own name, so only the password has to be said.
 */
data class PostgresqlDatabaseResponse(
    val name: String,
    val owner: String,
    val password: String,
    /** The admin user blcks creates with the database, and its password; what a link hands over. */
    val adminUser: String,
    val adminPassword: String,
    val users: List<PostgresqlDatabaseUserResponse>,
)

/**
 * One database user, what it may do, and the password it connects with. A name under two
 * databases is one role, so the password is the same in both.
 */
data class PostgresqlDatabaseUserResponse(
    val name: String,
    val admin: Boolean,
    val read: Boolean,
    val write: Boolean,
    val password: String,
)

/**
 * The passwords and the connections are read by the caller: the first are secrets only the service
 * manager decrypts, and the second belong to whatever is deployed right now.
 */
fun ServiceEntity.toResponse(
    version: Int,
    port: Int,
    superuser: String,
    password: String,
    databases: List<PostgresqlDatabaseResponse>,
    connections: List<PostgresqlConnectionResponse>,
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
    port = port,
    superuser = superuser,
    password = password,
    databases = databases,
    connections = connections,
    capabilities = capabilities,
    environmentStatus = environmentStatus,
)
