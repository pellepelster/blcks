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
    /** The superuser the role creates. Its password is per environment, in [connections]. */
    val superuser: String,
    /**
     * The databases the instance holds, each owned by a role of the same name. What the service is
     * configured to hold, so it reads the same wherever it runs; the passwords that go with them
     * belong to one environment's instance and are in [connections].
     */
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
 * One environment the instance runs in: the machine to reach it at, the deployment running there,
 * and the credentials of that machine's cluster.
 *
 * The passwords are here rather than on the service because each environment runs a cluster of its
 * own: two machines, two superusers, two sets of roles. Reading them per environment is what keeps
 * a staging credential from opening the production instance.
 */
data class PostgresqlConnectionResponse(
    val environmentId: String,
    val environmentName: String,
    val deployment: String,
    /** Null while the machine of that deployment has not reported its address back yet. */
    val host: String?,
    /** The superuser password of this environment's instance; empty while it has none. */
    val password: String,
    /** The role passwords of this environment's instance, one entry per database. */
    val databases: List<PostgresqlDatabaseCredentialsResponse>,
)

/**
 * One database and the users that may reach it - what the service is configured to hold. The owner
 * role carries the database's own name, so only the roles have to be said. The passwords are per
 * environment: see [PostgresqlDatabaseCredentialsResponse].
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
 * The credentials of one database on one environment's instance. A name under two databases is one
 * role of that cluster, so the password is the same in both - and different in every other
 * environment.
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

/**
 * The connections are read by the caller: they belong to whatever is deployed right now, and carry
 * the passwords, which are secrets only the service manager decrypts.
 */
fun ServiceEntity.toResponse(
    version: Int,
    port: Int,
    superuser: String,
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
    databases = databases,
    connections = connections,
    capabilities = capabilities,
    environmentStatus = environmentStatus,
)
