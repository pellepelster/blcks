package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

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
    /** The address of the machine the instance runs on, or null while nothing is deployed yet. */
    val host: String?,
    /**
     * Id of the deployment the service runs right now, or null while it has none. It is what the
     * console reads the instance's log from - a log belongs to the rollout that wrote it.
     */
    val deployment: String?,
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
 * The passwords, the host and the deployment are read by the caller: the first are secrets only
 * the service manager decrypts, and the other two belong to whatever is deployed right now.
 */
fun ServiceEntity.toResponse(
    version: Int,
    port: Int,
    superuser: String,
    password: String,
    databases: List<PostgresqlDatabaseResponse>,
    host: String?,
    deployment: String?,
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
    host = host,
    deployment = deployment,
)
