package de.solidblocks.cloud.controller.services.postgresqlstandalone

import de.solidblocks.base.SolidblocksTakeoutConfiguration
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.backend.takeout.TakeoutZipSink
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlCluster
import de.solidblocks.cloud.controller.services.postgresqlstandalone.model.PostgresqlDatabaseInfo
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.ssh.HostVerification
import de.solidblocks.ssh.SSHClient
import de.solidblocks.ssh.SSHKeyUtils
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Component
import java.io.OutputStream
import java.sql.Connection
import java.sql.DriverManager
import java.time.Instant
import kotlin.time.Duration.Companion.minutes

@Component
class PostgresqlDump(
    private val serverService: ServerService,
    private val takeoutConfiguration: SolidblocksTakeoutConfiguration,
) {
    private val logger = KotlinLogging.logger {}

    fun createTakeout(
        deployment: DeploymentEntity,
        version: Int,
        superuserPassword: String,
        zip: TakeoutZipSink,
    ) {
        val service = deployment.service

        val server =
            deployment.server
                ?: throw IllegalStateException("${deployment.logText()} has no server to export from")

        val view =
            serverService.get(server.id, adminPermissions())
                ?: throw IllegalStateException("${deployment.logText()} references unknown ${server.logText()}")

        val access =
            serverService.sshAccess(view.server)
                ?: throw IllegalStateException("${server.logText()} cannot be reached over ssh yet")

        SSHClient(
            access.host,
            SSHKeyUtils.loadKey(access.privateKey),
            HostVerification.Pinned(access.hostPublicKey),
            username = access.user,
        ).use { ssh ->
            val cluster =
                ssh.forwardPort(PostgresqlStandaloneService.PORT) { localPort ->
                    describe(localPort, superuserPassword)
                }

            logger.info { "${service.logText()} exports ${cluster.databases.size} databases" }

            val globals =
                zip.stream("$DATA_DIRECTORY/$GLOBALS_FILE") { target ->
                    run(ssh, globalsCommand(version), target)
                }

            val dumps =
                cluster.databases.map { database ->
                    val bytes =
                        zip.stream("$DATA_DIRECTORY/${database.name}$DUMP_SUFFIX", compress = false) { target ->
                            run(ssh, dumpCommand(version, database.name), target)
                        }

                    logger.info { "${service.logText()} exported database '${database.name}' ($bytes bytes)" }
                    database to bytes
                }

            zip.json(MANIFEST_FILE, manifest(deployment, version, cluster, globals, dumps))
        }
    }

    private fun run(
        ssh: SSHClient,
        command: String,
        target: OutputStream,
    ) {
        val result = ssh.command(command, target, takeoutConfiguration.commandTimeoutMinutes.minutes)

        if (result.exitCode != 0) {
            throw IllegalStateException("'$command' exited with ${result.exitCode}: ${result.stdErr.trim()}")
        }
    }

    private fun describe(
        localPort: Int,
        superuserPassword: String,
    ): PostgresqlCluster =
        DriverManager
            .getConnection(
                "jdbc:postgresql://localhost:$localPort/${PostgresqlStandaloneService.MAINTENANCE_DATABASE}",
                PostgresqlStandaloneService.SUPERUSER,
                superuserPassword,
            ).use { connection ->
                PostgresqlCluster(serverVersion(connection), databases(connection))
            }

    private fun serverVersion(connection: Connection): String =
        connection.createStatement().use { statement ->
            statement.executeQuery("select version()").use { rows ->
                if (rows.next()) rows.getString(1) else throw IllegalStateException("the cluster did not report a version")
            }
        }

    private fun databases(connection: Connection): List<PostgresqlDatabaseInfo> =
        connection.createStatement().use { statement ->
            statement.executeQuery(DATABASES_QUERY).use { rows ->
                val databases = mutableListOf<PostgresqlDatabaseInfo>()

                while (rows.next()) {
                    databases.add(
                        PostgresqlDatabaseInfo(
                            name = exportableName(rows.getString("name")),
                            owner = rows.getString("owner"),
                            encoding = rows.getString("encoding"),
                            collate = rows.getString("db_collate"),
                            ctype = rows.getString("db_ctype"),
                            sizeBytes = rows.getLong("size_bytes"),
                        ),
                    )
                }

                databases
            }
        }

    private fun manifest(
        deployment: DeploymentEntity,
        version: Int,
        cluster: PostgresqlCluster,
        globalsBytes: Long,
        dumps: List<Pair<PostgresqlDatabaseInfo, Long>>,
    ): Map<String, Any> {
        val service = deployment.service

        return mapOf(
            "tenant" to service.resourceGroup.tenant.name.name,
            "service" to service.name.name,
            "serviceResourceId" to service.resourceId.id,
            "deploymentResourceId" to deployment.resourceId.id,
            "postgresVersion" to version,
            "serverVersion" to cluster.serverVersion,
            "format" to DUMP_FORMAT,
            "globals" to
                mapOf(
                    "file" to "$DATA_DIRECTORY/$GLOBALS_FILE",
                    "bytes" to globalsBytes,
                ),
            "databases" to
                dumps.map { (database, bytes) ->
                    mapOf(
                        "name" to database.name,
                        "file" to "$DATA_DIRECTORY/${database.name}$DUMP_SUFFIX",
                        "owner" to database.owner,
                        "encoding" to database.encoding,
                        "collate" to database.collate,
                        "ctype" to database.ctype,
                        "sizeBytes" to database.sizeBytes,
                        "dumpBytes" to bytes,
                    )
                },
            "created" to Instant.now().toString(),
        )
    }

    companion object {
        const val DATA_DIRECTORY = "data"

        const val GLOBALS_FILE = "globals.sql"

        const val DUMP_SUFFIX = ".dump"

        const val MANIFEST_FILE = "takeout.json"

        const val DUMP_FORMAT = "custom"

        const val COMPRESSION = 6

        private const val SOCKET_DIRECTORY = "/var/run/postgresql"

        val DATABASE_NAME = Regex("[a-z][a-z0-9_-]{0,62}")

        val DATABASES_QUERY =
            """
            select datname as name,
                   pg_catalog.pg_get_userbyid(datdba) as owner,
                   pg_catalog.pg_encoding_to_char(encoding) as encoding,
                   datcollate as db_collate,
                   datctype as db_ctype,
                   pg_catalog.pg_database_size(datname) as size_bytes
            from pg_catalog.pg_database
            where not datistemplate
              and datallowconn
              and datname <> '${PostgresqlStandaloneService.MAINTENANCE_DATABASE}'
            order by datname
            """.trimIndent()

        fun exportableName(name: String): String {
            require(DATABASE_NAME.matches(name)) {
                "database '$name' cannot be exported: its name is not one this service could have created"
            }

            return name
        }

        fun globalsCommand(version: Int) = "${asPostgres(version, "pg_dumpall")} --globals-only --no-role-passwords --no-password"

        fun dumpCommand(
            version: Int,
            database: String,
        ) = "${asPostgres(version, "pg_dump")} --format=$DUMP_FORMAT --compress=$COMPRESSION " +
            "--create --quote-all-identifiers --no-password '${exportableName(database)}'"

        private fun asPostgres(
            version: Int,
            binary: String,
        ) = "sudo -n -u postgres /usr/lib/postgresql/$version/bin/$binary " +
            "--host=$SOCKET_DIRECTORY --port=${PostgresqlStandaloneService.PORT}"
    }
}
