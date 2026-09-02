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

/**
 * Exports what a postgresql-standalone deployment holds: the cluster's roles, then one dump per
 * database, each streamed off the machine into the archive as `pg_dump` produces it. Nothing is
 * written to the machine's disk and nothing is held in the controller's memory - the ssh channel's
 * window is what slows the dump down when the blob store cannot keep up with it.
 *
 * The two halves reach the cluster differently, on purpose:
 *
 * - **What there is to export** is asked over a forwarded port as jdbc, because the answer is data
 *   the controller has to work with - names to check, sizes to record - and a result set says
 *   exactly what a text output would have to be parsed for.
 * - **The dumps** run on the machine, where the binaries matching the cluster's major version
 *   already are, and only their bytes come back. They connect over the unix socket as the postgres
 *   user, which the role's `pg_hba.conf` takes by peer authentication, so the service's superuser
 *   password never reaches a command line or the machine's process table.
 */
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
                    // already compressed by pg_dump, which knows what it is compressing; deflating
                    // it again would cost cpu on every byte and save none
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

    /**
     * Runs one command and lets its stdout become the entry being written. A non-zero exit throws
     * with what the command said, which unwinds out of the archive and out of the blob store's
     * write - so a dump that failed half way leaves no archive claiming to hold it.
     */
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
                    // the passwords are blcks secrets, and an archive that anyone with the download
                    // link holds is no place for the hashes of them
                    "rolePasswords" to false,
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
            "consistency" to CONSISTENCY,
            "created" to Instant.now().toString(),
        )
    }

    companion object {
        const val DATA_DIRECTORY = "data"

        const val GLOBALS_FILE = "globals.sql"

        const val DUMP_SUFFIX = ".dump"

        const val MANIFEST_FILE = "takeout.json"

        const val DUMP_FORMAT = "custom"

        /** gzip, always built into the packaged binaries; the newer methods are not always there. */
        const val COMPRESSION = 6

        private const val SOCKET_DIRECTORY = "/var/run/postgresql"

        private const val CONSISTENCY =
            "each database is dumped in a snapshot of its own; the set is not one snapshot of the cluster"

        /**
         * What this service type lets a database be named. A cluster can hold a name far outside
         * it - someone connected and created one - and such a name is not put into a command line.
         * It fails the export instead: a takeout that quietly leaves a database out is worse than
         * one that says it found something it cannot describe.
         */
        val DATABASE_NAME = Regex("[a-z][a-z0-9_-]{0,62}")

        /**
         * Templates hold nothing of the tenant's, and `postgres` is the maintenance database the
         * cluster keeps for itself. `datallowconn` is what tells a database no dump could connect
         * to it.
         */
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

        /**
         * Roles, grants and tablespaces, so a restore elsewhere is not missing the roles its
         * databases are owned by. Without the password hashes: see the manifest.
         */
        fun globalsCommand(version: Int) = "${asPostgres(version, "pg_dumpall")} --globals-only --no-role-passwords --no-password"

        /**
         * The format `pg_restore` reads, so a restore can pick what it takes and run in parallel.
         * `--create` puts the `CREATE DATABASE` in the archive, and `--quote-all-identifiers` is
         * what makes a dump restorable into a later major version.
         *
         * [database] is quoted although [exportableName] has already ruled out everything a shell
         * would read as anything but a name.
         */
        fun dumpCommand(
            version: Int,
            database: String,
        ) = "${asPostgres(version, "pg_dump")} --format=$DUMP_FORMAT --compress=$COMPRESSION " +
            "--create --quote-all-identifiers --no-password '${exportableName(database)}'"

        /**
         * The binaries of the cluster's own major version, not the wrapper on the path: a dump has
         * to be taken by a client that is at least as new as the server it reads.
         */
        private fun asPostgres(
            version: Int,
            binary: String,
        ) = "sudo -n -u postgres /usr/lib/postgresql/$version/bin/$binary " +
            "--host=$SOCKET_DIRECTORY --port=${PostgresqlStandaloneService.PORT}"
    }
}
