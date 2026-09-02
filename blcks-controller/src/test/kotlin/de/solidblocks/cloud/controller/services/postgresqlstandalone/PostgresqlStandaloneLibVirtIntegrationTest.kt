package de.solidblocks.cloud.controller.services.postgresqlstandalone

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.services.postgresqlstandalone.PostgresqlStandaloneService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.testsupport.ApiClient
import de.solidblocks.cloud.controller.testsupport.LibVirtStack
import de.solidblocks.cloud.controller.testsupport.LogStoreClient
import de.solidblocks.cloud.controller.testsupport.RealSecurityTestConfiguration
import de.solidblocks.cloud.controller.testsupport.ServiceDeploymentIntegrationTestBase
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.ansible.AnsibleEventsRepository
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.keycloak.KeycloakManager
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import de.solidblocks.ssh.HostVerification
import de.solidblocks.ssh.SSHClient
import de.solidblocks.ssh.SSHKeyUtils
import de.solidblocks.victorialogs.LogsTenant
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotBeBlank
import io.kotest.matchers.string.shouldNotContain
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.until
import org.awaitility.kotlin.withPollInterval
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import java.time.Duration.ofMinutes
import java.time.Duration.ofSeconds
import java.util.Properties
import java.util.zip.ZipInputStream

/**
 * The postgresql-standalone path on the libvirt provider: a service is created with a version, the
 * deployment boots a domain on this machine and the `postgres_standalone` role installs the
 * instance on it - and at the end of it the test connects to that instance and asks it what it is.
 * `mise dev:controller:test:integration:libvirt:postgresql` runs it.
 *
 * Tagged `integration` because it needs qemu and the local stack up
 * (`mise env:local:clean-start`), the latter because the deployment ships the instance's journal
 * to the stack's log store.
 */
@ActiveProfiles(TEST_PROFILE)
@SpringBootTest(
    classes = [BackendServiceTestConfiguration::class],
    // a fixed (but free) port rather than a random one: the machine has to be told where to post
    // its ansible events before the context exists, so the port cannot be discovered afterwards
    webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
)
@Import(RealSecurityTestConfiguration::class)
@Tag("integration")
@ExtendWith(ModelTestbedExtension::class)
class PostgresqlStandaloneLibVirtIntegrationTest
    @Autowired
    constructor(
        @param:LocalServerPort port: Int,
        tenantService: TenantService,
        deploymentService: DeploymentService,
        serverService: ServerService,
        entityHealthService: EntityHealthService,
        ansibleEventsRepository: AnsibleEventsRepository,
        keycloakManager: KeycloakManager,
    ) : ServiceDeploymentIntegrationTestBase(
            port,
            tenantService,
            deploymentService,
            serverService,
            entityHealthService,
            ansibleEventsRepository,
            keycloakManager,
        ) {
        companion object {
            /** Claimed before the context starts, so the ansible events url can name it. */
            private val serverPort = LibVirtStack.freePort()

            /**
             * Not the default: what the create asked for has to be what ends up installed, and a
             * version that is also the default proves nothing about that.
             */
            private const val VERSION = 17

            /** What every instance writes once it is up; the record this test waits for. */
            private const val READY_MESSAGE = "ready to accept connections"

            /**
             * The databases the second test configures, and the user listed under both - with a
             * read grant on one and an admin grant on the other.
             */
            private const val DATABASE = "orders"
            private const val OTHER_DATABASE = "invoices"
            private const val READER = "reporting"

            /** Where the takeout test restores its dump; a database of its own, so it proves one. */
            private const val RESTORED_DATABASE = "orders_restored"

            /** And where it runs the sql the dump renders to, which is a different claim. */
            private const val SQL_DATABASE = "orders_sql"

            /** Scratch on the machine, for handing the dump back to the pg_restore that reads it. */
            private const val REMOTE_DUMP = "/tmp/takeout.dump"

            private const val REMOTE_SQL = "/tmp/takeout.sql"

            /** The cluster's own binaries, run as the user its `pg_hba.conf` takes by peer. */
            private const val AS_POSTGRES = "sudo -n -u postgres /usr/lib/postgresql/$VERSION/bin"

            private const val SOCKET = "--host=/var/run/postgresql --port=${PostgresqlStandaloneService.PORT}"

            @JvmStatic
            @DynamicPropertySource
            fun ports(registry: DynamicPropertyRegistry) {
                LibVirtStack.properties(registry, serverPort, ansibleEventsUrl(serverPort))
            }
        }

        /** The base keeps its own; the takeout test needs one to open an ssh session of its own. */
        private val servers = serverService

        private val libvirt = LibvirtWrapper()

        private val logStore = LogStoreClient(LibVirtStack.storeUrl)

        override val serverTypeName = "small"

        override fun seedProvider(admin: ApiClient) {
            admin.post("/api/v1/admin/providers/libvirt", mapOf("name" to LibVirtStack.PROVIDER)).successful()
        }

        override fun seedServerTypes(admin: ApiClient) {
            LibVirtStack.serverTypes().forEach { admin.post("/api/v1/admin/server-types", it).successful() }
        }

        override fun machineExists(name: String) = libvirt.list().contains(name)

        /** A domain left behind keeps its disk image and its name. */
        override fun destroyMachine(name: String) = libvirt.destroy(name)

        @Test
        fun `a postgresql-standalone service is created with a version and deployed as a running database`() {
            val registered = registerTenant()
            val api = tenantApi(registered)

            seedProvider(adminApi())
            seedServerTypes(adminApi())

            val service =
                api
                    .post(
                        "/api/v1/services/postgresql-standalone",
                        mapOf("name" to randomName("db"), "version" to VERSION),
                    ).successful()
                    .json()
            service["type"].asText() shouldBe PostgresqlStandaloneService.TYPE
            // what the create asked for is the service, and it is there before anything is
            // deployed; the credentials are not, because they belong to one environment's cluster
            service["version"].asInt() shouldBe VERSION
            service["port"].asInt() shouldBe PostgresqlStandaloneService.PORT
            service["superuser"].asText() shouldBe PostgresqlStandaloneService.SUPERUSER
            // nothing is deployed yet, so there is nowhere to reach it and no cluster to hold a
            // password
            service["connections"].shouldBeEmpty()

            val deployed = deploy(api, registered.tenant, service)

            // the service now reports the machine its instance runs on, under the environment it
            // was deployed into - which is the machine the deployment created
            val address = deployed.server.ipAddressV4.shouldNotBeNull()
            val connection = connection(api, service)
            connection["host"].asText() shouldBe address
            connection["environmentId"].asText() shouldBe
                deployed.deployment.environment.id.uuid
                    .toString()
            val password = connection["password"].asText()
            password.shouldNotBeBlank()

            // The point of the whole path: the role did not just run, it left a database behind.
            // The instance answers on its port, the superuser logs in with the password this
            // environment's cluster was given, and the cluster is the major version that was
            // chosen - not the role's own default.
            await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
                runCatching { connect(address, password).use { true } }.getOrDefault(false)
            }

            connect(address, password).use { connection ->
                connection.query("SELECT current_setting('is_superuser')") shouldBe "on"
                connection.query("SELECT current_setting('server_version_num')::int / 10000") shouldBe "$VERSION"
            }

            // And the controller reaches the same cluster the way its own health check does -
            // over an ssh session to the machine and a forwarded port, not over the address this
            // test dials directly.
            awaitDeploymentHealthy(deployed)

            verifyLogsShipped(deployed.deployment)
        }

        /**
         * The other half of what a deployment provisions: the role installs the cluster, and the
         * postgresql provisioners then reach into it over an ssh tunnel and create what the
         * service says it holds. The point of the test is the last two blocks - the grant is not
         * a row somewhere, it is what the reporting user may and may not do.
         */
        @Test
        fun `the databases and users a service is configured with are created inside the instance`() {
            val registered = registerTenant()
            val api = tenantApi(registered)

            seedProvider(adminApi())
            seedServerTypes(adminApi())

            val service =
                api
                    .post(
                        "/api/v1/services/postgresql-standalone",
                        mapOf("name" to randomName("db"), "version" to VERSION),
                    ).successful()
                    .json()

            // configured before the deployment, so the version it pins is the one holding them
            val configured =
                api
                    .put(
                        "/api/v1/services/postgresql-standalone/${service["id"].asText()}",
                        mapOf(
                            "databases" to
                                listOf(
                                    mapOf("name" to DATABASE, "users" to listOf(mapOf("name" to READER, "read" to true))),
                                    // the same role again, so the apply has to create it once and
                                    // grant it twice rather than build two roles of one name
                                    mapOf("name" to OTHER_DATABASE, "users" to listOf(mapOf("name" to READER, "admin" to true))),
                                ),
                        ),
                    ).successful()
                    .json()

            // the configuration is the service's, whatever it runs on
            configured["databases"].map { it["name"].asText() }.toSet() shouldBe setOf(DATABASE, OTHER_DATABASE)
            configured["databases"].flatMap { it["users"] }.map { it["name"].asText() }.toSet() shouldBe setOf(READER)

            val address = deploy(api, registered.tenant, service).server.ipAddressV4.shouldNotBeNull()

            // and the passwords are this environment's cluster's, so they are read once there is
            // one - the deployment is what makes the pair that holds them
            val credentials = connection(api, service)
            val superuserPassword = credentials["password"].asText()
            val database = credentials["databases"].single { it["name"].asText() == DATABASE }
            val ownerPassword = database["password"].asText()
            val readerPassword = database["users"].single()["password"].asText()
            listOf(superuserPassword, ownerPassword, readerPassword).forEach { it.shouldNotBeBlank() }
            // one role, so both databases report the same password for it
            credentials["databases"].flatMap { it["users"] }.map { it["password"].asText() }.distinct() shouldHaveSize 1

            await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
                runCatching { connect(address, superuserPassword).use { true } }.getOrDefault(false)
            }

            // the database is there, and its owner is the role named after it
            connect(address, superuserPassword).use {
                it.query("SELECT pg_catalog.pg_get_userbyid(datdba) FROM pg_database WHERE datname = '$DATABASE'") shouldBe DATABASE
            }

            // the owner connects with its own password and owns what it creates
            connect(address, ownerPassword, user = DATABASE, database = DATABASE).use {
                it.createStatement().use { statement ->
                    statement.execute("CREATE TABLE numbers (id INT)")
                    statement.execute("INSERT INTO numbers VALUES (1)")
                }
            }

            // and the read grant is a read grant: the table was created after it was applied, so
            // this is the default privileges the grant set doing their work
            connect(address, readerPassword, user = READER, database = DATABASE).use { connection ->
                connection.query("SELECT count(*) FROM numbers") shouldBe "1"
                shouldThrow<SQLException> {
                    connection.createStatement().use { statement -> statement.execute("INSERT INTO numbers VALUES (2)") }
                }
            }

            // the same role in the other database, where it was given admin instead - which is
            // the point of one role holding a grant per database rather than one grant
            connect(address, readerPassword, user = READER, database = OTHER_DATABASE).use { connection ->
                connection.createStatement().use { statement -> statement.execute("CREATE TABLE letters (letter TEXT)") }
            }
        }

        /**
         * The takeout path, all of it: a deployed instance with a row in it is exported, the
         * archive is downloaded over the api the way a tenant downloads it, and what came out of
         * `pg_dump` is read back two ways - as the sql it renders to, run statement by statement,
         * and as the archive it is, restored straight into a database. Nothing short of that says
         * a dump is a backup rather than a file.
         */
        @Test
        fun `a takeout of a deployed instance holds valid sql that restores into a working database`() {
            val registered = registerTenant()
            val api = tenantApi(registered)

            seedProvider(adminApi())
            seedServerTypes(adminApi())

            val service =
                api
                    .post(
                        "/api/v1/services/postgresql-standalone",
                        mapOf("name" to randomName("db"), "version" to VERSION),
                    ).successful()
                    .json()

            val configured =
                api
                    .put(
                        "/api/v1/services/postgresql-standalone/${service["id"].asText()}",
                        mapOf("databases" to listOf(mapOf("name" to DATABASE))),
                    ).successful()
                    .json()

            configured["databases"].single()["name"].asText() shouldBe DATABASE

            val deployed = deploy(api, registered.tenant, service)
            val address = deployed.server.ipAddressV4.shouldNotBeNull()

            // the credentials of the cluster this environment got, which the deployment made
            val credentials = connection(api, service)
            val superuserPassword = credentials["password"].asText()
            val ownerPassword = credentials["databases"].single { it["name"].asText() == DATABASE }["password"].asText()

            await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
                runCatching { connect(address, superuserPassword).use { true } }.getOrDefault(false)
            }

            // something to find again on the other side of the archive
            connect(address, ownerPassword, user = DATABASE, database = DATABASE).use {
                it.createStatement().use { statement ->
                    statement.execute("CREATE TABLE numbers (id INT)")
                    statement.execute("INSERT INTO numbers VALUES (42)")
                }
            }

            val takeout = api.post("/api/v1/takeouts", mapOf("service" to service["id"].asText())).successful().json()
            val takeoutId = takeout["id"].asText()

            await atMost ofMinutes(5) withPollInterval ofSeconds(5) until {
                takeoutStatus(api, takeoutId)["status"].asText() in setOf("finished", "failed")
            }

            val finished = takeoutStatus(api, takeoutId)
            withClue(finished.toString()) { finished["status"].asText() shouldBe "finished" }

            val archive = api.getBytes("/api/v1/takeouts/$takeoutId").successful().bytes

            // what the row promises about the archive is what the download is
            archive.size.toLong() shouldBe finished["sizeBytes"].asLong()
            sha256(archive) shouldBe finished["sha256"].asText()

            val entries = entries(archive)
            entries.keys shouldContainAll setOf("takeout.json", "data/globals.sql", "data/$DATABASE.dump")

            val manifest = ObjectMapper().readTree(entries.getValue("takeout.json"))
            manifest["postgresVersion"].asInt() shouldBe VERSION
            manifest["serverVersion"].asText() shouldContain "PostgreSQL $VERSION"
            manifest["databases"].single()["name"].asText() shouldBe DATABASE
            manifest["databases"].single()["dumpBytes"].asLong() shouldBe entries.getValue("data/$DATABASE.dump").size.toLong()

            // sql, and all of it: pg_dumpall writes that last line once it has written everything
            // before it, so a stream that broke half way cannot carry it
            val globals = String(entries.getValue("data/globals.sql"))
            globals shouldContain "CREATE ROLE"
            globals shouldContain DATABASE
            globals shouldContain "PostgreSQL database cluster dump complete"
            // the passwords are blcks secrets; an archive anyone with the link holds is no place
            // for the hashes of them
            globals shouldNotContain "SCRAM-SHA-256"

            connect(address, superuserPassword).use { connection ->
                connection.createStatement().use {
                    it.execute("CREATE DATABASE $SQL_DATABASE")
                    it.execute("CREATE DATABASE $RESTORED_DATABASE")
                }
            }

            onMachine(deployed, entries.getValue("data/$DATABASE.dump")) { ssh ->
                // what the dump holds, written out as the sql that would recreate it. The
                // identifiers are quoted because the dump was taken that way.
                val sql = ssh.execute("$AS_POSTGRES/pg_restore --file=- $REMOTE_DUMP")
                sql shouldContain "CREATE TABLE \"public\".\"numbers\""
                sql shouldContain "COPY \"public\".\"numbers\""
                sql shouldContain "PostgreSQL database dump complete"

                // and it is valid sql rather than sql-shaped text: postgres parses and runs every
                // statement of it, and ON_ERROR_STOP makes the first one it cannot fail the run
                ssh.execute("$AS_POSTGRES/pg_restore --file=$REMOTE_SQL $REMOTE_DUMP")
                ssh.execute(
                    "$AS_POSTGRES/psql $SOCKET --dbname=$SQL_DATABASE --set=ON_ERROR_STOP=1 --quiet --file=$REMOTE_SQL",
                )

                // the archive also restores as an archive, which is how a tenant restores it
                ssh.execute("$AS_POSTGRES/pg_restore $SOCKET --dbname=$RESTORED_DATABASE --exit-on-error $REMOTE_DUMP")
            }

            // both ways round: the row is there, which is what all of it was for
            listOf(SQL_DATABASE, RESTORED_DATABASE).forEach { database ->
                connect(address, superuserPassword, database = database).use {
                    it.query("SELECT id FROM numbers") shouldBe "42"
                }
            }
        }

        private fun takeoutStatus(
            api: ApiClient,
            takeoutId: String,
        ): JsonNode = api.get("/api/v1/takeouts/$takeoutId/status").successful().json()

        /**
         * Hands [block] a session on the machine the archive came from, with [dump] put back on it
         * - so what reads the dump is the same `pg_dump` build that wrote it, which is also what a
         * tenant restoring elsewhere has to match.
         *
         * The upload carries the local file's mode and a temporary file is created private to its
         * owner, so without the chmod the postgres user could not read what it is handed.
         */
        private fun <T> onMachine(
            deployed: Deployed,
            dump: ByteArray,
            block: (SSHClient) -> T,
        ): T {
            val access = servers.sshAccess(deployed.server).shouldNotBeNull()
            val local = Files.createTempFile("takeout", ".dump")

            try {
                Files.write(local, dump)

                return SSHClient(
                    access.host,
                    SSHKeyUtils.loadKey(access.privateKey),
                    HostVerification.Pinned(access.hostPublicKey),
                    username = access.user,
                ).use { ssh ->
                    ssh.upload(local, REMOTE_DUMP)
                    ssh.execute("chmod 0644 $REMOTE_DUMP")
                    block(ssh)
                }
            } finally {
                Files.deleteIfExists(local)
            }
        }

        /** Runs [line] and hands back its stdout, failing with what it wrote to stderr. */
        private fun SSHClient.execute(line: String): String {
            val result = command(line)
            withClue("'$line' said: ${result.stdErr}") { result.exitCode shouldBe 0 }
            return result.stdOut
        }

        private fun entries(archive: ByteArray): Map<String, ByteArray> =
            ZipInputStream(ByteArrayInputStream(archive)).use { zip ->
                val entries = mutableMapOf<String, ByteArray>()

                while (true) {
                    val entry = zip.nextEntry ?: break
                    entries[entry.name] = zip.readBytes()
                }

                entries
            }

        private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        /**
         * The server's own log reached the store. A PostgreSQL instance writes what it has to say
         * to its own log file rather than to the journal, so this is the half of the shipping that
         * the unit's journal alone would not cover - and the level is a field, because the shipper
         * read the record as the json document postgres wrote.
         *
         * Filed under the deployment's own tenant, which is what the machine's token names, and
         * not under the root tenant the platform's own writers use.
         */
        private fun verifyLogsShipped(deployment: DeploymentEntity) {
            val serviceResourceId = deployment.service.resourceId
            val tenant = LogsTenant(deployment.service.resourceGroup.tenant.logsAccountId, deployment.environment.logsProjectId)

            await atMost ofMinutes(3) withPollInterval ofSeconds(10) until {
                queryLogs(serviceResourceId, tenant).any { it.contains(READY_MESSAGE) }
            }

            val records = queryLogs(serviceResourceId, tenant)
            records.shouldNotBeEmpty()
            records.first { it.contains(READY_MESSAGE) }.let { record ->
                // the severity postgres calls its ordinary one, arriving as a field rather than
                // as text somebody has to scrape it back out of
                record shouldContain "\"level\":\"LOG\""
                record shouldContain "\"deployment_resource_id\":\"${deployment.resourceId.id}\""
                // the unit is named for the instance, which carries the tenant and the
                // environment as well as the service
                record shouldContain "\"unit\":\"postgresql@$VERSION-${ModelConstants.postgresInstanceId(deployment)}.service\""
            }

            // the deployment log view reads this tenant and no other, so a record in root is a
            // record the view never shows
            queryLogs(serviceResourceId, LogsTenant.ROOT).shouldBeEmpty()
        }

        private fun queryLogs(
            serviceResourceId: ServiceResourceId,
            tenant: LogsTenant,
        ) = logStore.query("service_resource_id:\"$serviceResourceId\"", tenant)

        /**
         * What the service reports for the one environment it runs in: where its instance is
         * reached, and the credentials of that instance's cluster.
         *
         * The passwords belong to the service/environment pair rather than to the service, because
         * each environment runs a cluster of its own - so they exist only once a deployment has
         * made that pair, and every caller reads them after it deployed.
         */
        private fun connection(
            api: ApiClient,
            service: JsonNode,
        ): JsonNode =
            api
                .get("/api/v1/services/postgresql-standalone/${service["id"].asText()}")
                .successful()
                .json()["connections"]
                .single()

        /** A connection to the deployed instance; tls is off, the same way a client on the machine's network reaches it. */
        private fun connect(
            host: String,
            password: String,
            user: String = PostgresqlStandaloneService.SUPERUSER,
            database: String = "postgres",
        ): Connection {
            val properties =
                Properties().apply {
                    setProperty("user", user)
                    setProperty("password", password)
                    setProperty("sslmode", "disable")
                    setProperty("connectTimeout", "5")
                    setProperty("loginTimeout", "5")
                }
            return DriverManager.getConnection(
                "jdbc:postgresql://$host:${PostgresqlStandaloneService.PORT}/$database",
                properties,
            )
        }

        private fun Connection.query(sql: String): String =
            createStatement().use { statement ->
                statement.executeQuery(sql).use { rs ->
                    rs.next()
                    rs.getString(1)
                }
            }
    }
