package de.solidblocks.cloud.controller.services.postgresqlstandalone

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.services.postgresqlstandalone.PostgresqlStandaloneService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.testsupport.ApiClient
import de.solidblocks.cloud.controller.testsupport.BackupRepository
import de.solidblocks.cloud.controller.testsupport.LibVirtStack
import de.solidblocks.cloud.controller.testsupport.LogStoreClient
import de.solidblocks.cloud.controller.testsupport.MetricsStoreClient
import de.solidblocks.cloud.controller.testsupport.RealSecurityTestConfiguration
import de.solidblocks.cloud.controller.testsupport.ServiceDeploymentIntegrationTestBase
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import de.solidblocks.cloud.controller.testsupport.labelValues
import de.solidblocks.cloud.controller.testsupport.verifyHostMetricsShipped
import de.solidblocks.cloud.controller.testsupport.verifyLogsShipped
import de.solidblocks.cloud.controller.testsupport.verifyNoActivityLogErrors
import de.solidblocks.cloud.controller.testsupport.verifyServiceMetricsShipped
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.ansible.AnsibleEventsRepository
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.syft.ServerSyftReportsRepository
import de.solidblocks.core.secret.SecretService
import de.solidblocks.keycloak.KeycloakManager
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import de.solidblocks.ssh.HostVerification
import de.solidblocks.ssh.SSHClient
import de.solidblocks.ssh.SSHKeyUtils
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.longs.shouldBeLessThan
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotBeBlank
import io.kotest.matchers.string.shouldNotContain
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.until
import org.awaitility.kotlin.withPollInterval
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assumptions.assumeTrue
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
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.time.Duration.Companion.minutes

@ActiveProfiles(TEST_PROFILE)
@SpringBootTest(
    classes = [BackendServiceTestConfiguration::class],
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
        private val secretService: SecretService,
        private val serverSyftReportsRepository: ServerSyftReportsRepository,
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
            private val serverPort = LibVirtStack.freePort()

            private const val VERSION = 17

            private const val READY_MESSAGE = "ready to accept connections"

            private const val RESTORE_TABLE = "restore_marker"

            private const val DATABASE = "orders"
            private const val OTHER_DATABASE = "invoices"
            private const val READER = "reporting"

            private const val RESTORED_DATABASE = "orders_restored"

            private const val SQL_DATABASE = "orders_sql"

            private const val REMOTE_DUMP = "/tmp/takeout.dump"

            private const val REMOTE_SQL = "/tmp/takeout.sql"

            private const val AS_POSTGRES = "sudo -n -u postgres /usr/lib/postgresql/$VERSION/bin"

            private const val SOCKET = "--host=/var/run/postgresql --port=${PostgresqlStandaloneService.PORT}"

            @JvmStatic
            @DynamicPropertySource
            fun ports(registry: DynamicPropertyRegistry) {
                LibVirtStack.properties(registry, serverPort)
            }
        }

        private val servers = serverService

        private val libvirt = LibvirtWrapper()

        private val logStore = LogStoreClient(LibVirtStack.storeUrl)

        private val metricsStore = MetricsStoreClient(LibVirtStack.metricsStoreUrl)

        override val serverTypeName = "small"

        override fun seedProvider(admin: ApiClient) {
            admin.post("/api/v1/admin/providers/libvirt", mapOf("name" to LibVirtStack.PROVIDER)).successful()

            BackupRepository.seedProvider(admin)
        }

        override fun seedServerTypes(admin: ApiClient) {
            LibVirtStack.serverTypes().forEach { admin.post("/api/v1/admin/server-types", it).successful() }
        }

        override fun machineExists(name: String) = libvirt.list().contains(name)

        override fun destroyMachine(name: String) = libvirt.destroy(name)

        private var tenantUnderTest: String? = null

        private var tenantResourceIdUnderTest: String? = null

        private fun registerTrackedTenant() =
            registerTenant().also {
                tenantUnderTest = it.tenant.name.name
                tenantResourceIdUnderTest = "${it.tenant.resourceId}"
            }

        private fun newEnvironment(
            api: ApiClient,
            name: String,
        ) = createEnvironment(api, name)

        private fun awaitBackupRepository(environment: JsonNode) =
            environment.also {
                BackupRepository.awaitOn(secretService, EnvironmentId(UUID.fromString(it["id"].asText())))
            }

        @AfterEach
        fun deleteTenantAndItsObjectStorage() {
            val tenant = tenantUnderTest ?: return
            tenantUnderTest = null

            val resourceId = tenantResourceIdUnderTest ?: return
            tenantResourceIdUnderTest = null

            BackupRepository.deleteTenantAndItsObjectStorage(adminApi(), tenant, resourceId)
        }

        @Test
        fun `a postgresql-standalone service is deployed into an added environment, and again after the delete`() {
            assumeTrue(BackupRepository.CONFIGURED, BackupRepository.REQUIREMENT)

            val registered = registerTrackedTenant()
            val api = tenantApi(registered)

            seedProvider(adminApi())
            seedServerTypes(adminApi())

            val environmentName = randomName("staging")
            val environment = newEnvironment(api, environmentName)
            environment["name"].asText() shouldBe environmentName
            environment["publicDefault"].asBoolean() shouldBe false
            defaultEnvironment(api)["name"].asText() shouldBe ModelConstants.DEFAULT_ENVIRONMENT_NAME

            val service =
                api
                    .post(
                        "/api/v1/services/postgresql-standalone",
                        mapOf("name" to randomName("db"), "version" to VERSION),
                    ).successful()
                    .json()
            service["type"].asText() shouldBe PostgresqlStandaloneService.TYPE
            service["version"].asInt() shouldBe VERSION
            service["port"].asInt() shouldBe PostgresqlStandaloneService.PORT
            service["superuser"].asText() shouldBe PostgresqlStandaloneService.SUPERUSER
            service["endpoints"].shouldBeEmpty()

            val deployed = deploy(api, registered.tenant, service, awaitBackupRepository(environment))

            deployed.deployment.environment.name.name shouldBe environmentName
            machineName(deployed) shouldContain deployed.deployment.environment.resourceId.id

            val address = deployed.server.ipAddressV4.shouldNotBeNull()
            val endpoint = endpoint(api, service)
            endpoint["host"].asText() shouldBe address
            endpoint["environmentId"].asText() shouldBe
                deployed.deployment.environment.id.uuid
                    .toString()
            val password = credentials(api, service)["password"].asText()
            password.shouldNotBeBlank()

            await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
                runCatching { connect(address, password).use { true } }.getOrDefault(false)
            }

            connect(address, password).use { connection ->
                connection.query("SELECT current_setting('is_superuser')") shouldBe "on"
                connection.query("SELECT current_setting('server_version_num')::int / 10000") shouldBe "$VERSION"
            }

            awaitDeploymentHealthy(deployed)

            val backup = awaitFirstBackup(api, service, deployed).backups.first()
            backup["type"].asText() shouldBe "full"
            backup["error"].asBoolean() shouldBe false
            backup["repositorySizeBytes"].asLong() shouldBeLessThan backup["databaseSizeBytes"].asLong()

            verifyShipped(deployed)

            verifySbomReported(deployed.server, serverSyftReportsRepository)

            val marker = randomName("marker")
            connect(address, password).use { connection ->
                connection.createStatement().use { statement ->
                    statement.execute("CREATE TABLE $RESTORE_TABLE (marker text)")
                    statement.execute("INSERT INTO $RESTORE_TABLE VALUES ('$marker')")
                    statement.execute("CHECKPOINT")
                }
            }

            api.verifyNoActivityLogErrors()

            deleteAndAwaitStopped(api, deployed, address, password)

            val redeployed = deploy(api, registered.tenant, service, environment)
            redeployed.server.id shouldNotBe deployed.server.id
            redeployed.server.name shouldBe deployed.server.name

            val redeployedAddress = redeployed.server.ipAddressV4.shouldNotBeNull()
            redeployedAddress shouldNotBe address

            val redeployedEndpoint = endpoint(api, service)
            redeployedEndpoint["host"].asText() shouldBe redeployedAddress
            val redeployedPassword = credentials(api, service)["password"].asText()

            await atMost ofMinutes(5) withPollInterval ofSeconds(5) until {
                runCatching { connect(redeployedAddress, redeployedPassword).use { true } }.getOrDefault(false)
            }

            connect(redeployedAddress, redeployedPassword).use { connection ->
                connection.query("SELECT current_setting('is_superuser')") shouldBe "on"
                connection.query("SELECT current_setting('server_version_num')::int / 10000") shouldBe "$VERSION"
            }

            await atMost ofMinutes(10) withPollInterval ofSeconds(15) until {
                runCatching {
                    connect(redeployedAddress, redeployedPassword).use {
                        it.query("SELECT marker FROM $RESTORE_TABLE") == marker
                    }
                }.getOrDefault(false)
            }

            awaitDeploymentHealthy(redeployed)

            api.verifyNoActivityLogErrors()
        }

        @Test
        fun `an instance whose machine is destroyed is rebuilt and restored from its backup`() {
            assumeTrue(BackupRepository.CONFIGURED, BackupRepository.REQUIREMENT)

            val registered = registerTrackedTenant()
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

            val deployed = deploy(api, registered.tenant, service, awaitBackupRepository(defaultEnvironment(api)))
            val address = deployed.server.ipAddressV4.shouldNotBeNull()
            val password = credentials(api, service)["password"].asText()

            await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
                runCatching { connect(address, password).use { true } }.getOrDefault(false)
            }

            awaitFirstBackup(api, service, deployed)

            val marker = randomName("marker")
            connect(address, password).use { connection ->
                connection.createStatement().use { statement ->
                    statement.execute("CREATE TABLE $RESTORE_TABLE (marker text)")
                    statement.execute("INSERT INTO $RESTORE_TABLE VALUES ('$marker')")
                    statement.execute("CHECKPOINT")
                }
            }

            takeBackup(deployed)
            await
                .atMost(ofMinutes(3))
                .pollInterval(ofSeconds(15))
                .until({ backups(api, service, deployed).backups.size }, { it == 2 })

            verifyShipped(deployed)
            api.verifyNoActivityLogErrors()

            val machine = machineName(deployed)
            withClue("the machine to destroy has to exist") { machineExists(machine) shouldBe true }

            libvirt.destroy(machine)
            machineExists(machine) shouldBe false

            await atMost ofMinutes(20) withPollInterval ofSeconds(15) until { machineExists(machine) }

            val rebuilt =
                await
                    .atMost(ofMinutes(20))
                    .pollInterval(ofSeconds(15))
                    .until({ servers.get(deployed.server.id, adminPermissions())?.server?.ipAddressV4 }, { it != null })
                    .shouldNotBeNull()

            await atMost ofMinutes(20) withPollInterval ofSeconds(15) until {
                runCatching { connect(rebuilt, password).use { true } }.getOrDefault(false)
            }

            await atMost ofMinutes(10) withPollInterval ofSeconds(15) until {
                runCatching {
                    connect(rebuilt, password).use { it.query("SELECT marker FROM $RESTORE_TABLE") == marker }
                }.getOrDefault(false)
            }

            deleteAndAwaitStopped(api, deployed, rebuilt, password)

            api.verifyNoActivityLogErrors()
        }

        @Test
        fun `the databases and users a service is configured with are created inside the instance`() {
            assumeTrue(BackupRepository.CONFIGURED, BackupRepository.REQUIREMENT)

            val registered = registerTrackedTenant()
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
                        mapOf(
                            "databases" to
                                listOf(
                                    mapOf("name" to DATABASE, "users" to listOf(mapOf("name" to READER, "read" to true))),
                                    mapOf("name" to OTHER_DATABASE, "users" to listOf(mapOf("name" to READER, "admin" to true))),
                                ),
                        ),
                    ).successful()
                    .json()

            configured["databases"].map { it["name"].asText() }.toSet() shouldBe setOf(DATABASE, OTHER_DATABASE)
            configured["databases"].flatMap { it["users"] }.map { it["name"].asText() }.toSet() shouldBe setOf(READER)

            val deployed = deploy(api, registered.tenant, service, awaitBackupRepository(defaultEnvironment(api)))
            val address = deployed.server.ipAddressV4.shouldNotBeNull()

            val credentials = credentials(api, service)
            val superuserPassword = credentials["password"].asText()
            val database = credentials["databases"].single { it["name"].asText() == DATABASE }
            val ownerPassword = database["password"].asText()
            val readerPassword = database["users"].single()["password"].asText()
            listOf(superuserPassword, ownerPassword, readerPassword).forEach { it.shouldNotBeBlank() }
            credentials["databases"].flatMap { it["users"] }.map { it["password"].asText() }.distinct() shouldHaveSize 1

            await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
                runCatching { connect(address, superuserPassword).use { true } }.getOrDefault(false)
            }

            connect(address, superuserPassword).use {
                it.query("SELECT pg_catalog.pg_get_userbyid(datdba) FROM pg_database WHERE datname = '$DATABASE'") shouldBe DATABASE
            }

            connect(address, ownerPassword, user = DATABASE, database = DATABASE).use {
                it.createStatement().use { statement ->
                    statement.execute("CREATE TABLE numbers (id INT)")
                    statement.execute("INSERT INTO numbers VALUES (1)")
                }
            }

            connect(address, readerPassword, user = READER, database = DATABASE).use { connection ->
                connection.query("SELECT count(*) FROM numbers") shouldBe "1"
                shouldThrow<SQLException> {
                    connection.createStatement().use { statement -> statement.execute("INSERT INTO numbers VALUES (2)") }
                }
            }

            connect(address, readerPassword, user = READER, database = OTHER_DATABASE).use { connection ->
                connection.createStatement().use { statement -> statement.execute("CREATE TABLE letters (letter TEXT)") }
            }

            verifyShipped(deployed)
            api.verifyNoActivityLogErrors()

            deleteAndAwaitStopped(api, deployed, address, superuserPassword)

            api.verifyNoActivityLogErrors()
        }

        @Test
        fun `a takeout of a deployed instance holds valid sql that restores into a working database`() {
            assumeTrue(BackupRepository.CONFIGURED, BackupRepository.REQUIREMENT)

            val registered = registerTrackedTenant()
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

            val deployed = deploy(api, registered.tenant, service, awaitBackupRepository(defaultEnvironment(api)))
            val address = deployed.server.ipAddressV4.shouldNotBeNull()

            val credentials = credentials(api, service)
            val superuserPassword = credentials["password"].asText()
            val ownerPassword = credentials["databases"].single { it["name"].asText() == DATABASE }["password"].asText()

            await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
                runCatching { connect(address, superuserPassword).use { true } }.getOrDefault(false)
            }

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

            archive.size.toLong() shouldBe finished["sizeBytes"].asLong()
            sha256(archive) shouldBe finished["sha256"].asText()

            val entries = entries(archive)
            entries.keys shouldContainAll setOf("takeout.json", "data/globals.sql", "data/$DATABASE.dump")

            val manifest = ObjectMapper().readTree(entries.getValue("takeout.json"))
            manifest["postgresVersion"].asInt() shouldBe VERSION
            manifest["serverVersion"].asText() shouldContain "PostgreSQL $VERSION"
            manifest["databases"].single()["name"].asText() shouldBe DATABASE
            manifest["databases"].single()["dumpBytes"].asLong() shouldBe entries.getValue("data/$DATABASE.dump").size.toLong()

            val globals = String(entries.getValue("data/globals.sql"))
            globals shouldContain "CREATE ROLE"
            globals shouldContain DATABASE
            globals shouldContain "PostgreSQL database cluster dump complete"
            globals shouldNotContain "SCRAM-SHA-256"

            connect(address, superuserPassword).use { connection ->
                connection.createStatement().use {
                    it.execute("CREATE DATABASE $SQL_DATABASE")
                    it.execute("CREATE DATABASE $RESTORED_DATABASE")
                }
            }

            onMachine(deployed, entries.getValue("data/$DATABASE.dump")) { ssh ->
                val sql = ssh.execute("$AS_POSTGRES/pg_restore --file=- $REMOTE_DUMP")
                sql shouldContain "CREATE TABLE \"public\".\"numbers\""
                sql shouldContain "COPY \"public\".\"numbers\""
                sql shouldContain "PostgreSQL database dump complete"

                ssh.execute("$AS_POSTGRES/pg_restore --file=$REMOTE_SQL $REMOTE_DUMP")
                ssh.execute(
                    "$AS_POSTGRES/psql $SOCKET --dbname=$SQL_DATABASE --set=ON_ERROR_STOP=1 --quiet --file=$REMOTE_SQL",
                )

                ssh.execute("$AS_POSTGRES/pg_restore $SOCKET --dbname=$RESTORED_DATABASE --exit-on-error $REMOTE_DUMP")
            }

            listOf(SQL_DATABASE, RESTORED_DATABASE).forEach { database ->
                connect(address, superuserPassword, database = database).use {
                    it.query("SELECT id FROM numbers") shouldBe "42"
                }
            }

            verifyShipped(deployed)
            api.verifyNoActivityLogErrors()

            deleteAndAwaitStopped(api, deployed, address, superuserPassword)

            api.verifyNoActivityLogErrors()
        }

        private fun deleteAndAwaitStopped(
            api: ApiClient,
            deployed: Deployed,
            address: String,
            password: String,
        ) {
            deleteDeployment(api, deployed)

            await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
                !runCatching { connect(address, password).use { true } }.getOrDefault(false)
            }
        }

        private fun takeoutStatus(
            api: ApiClient,
            takeoutId: String,
        ): JsonNode = api.get("/api/v1/takeouts/$takeoutId/status").successful().json()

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

        private fun verifyShipped(deployed: Deployed) {
            val deployment = deployed.deployment
            val server = deployed.server

            logStore.verifyLogsShipped(
                deployment,
                server,
                unit = "postgresql@$VERSION-${ModelConstants.postgresInstanceResourceName(deployment)}.service",
                matching = { it.contains(READY_MESSAGE) },
                alsoContains = listOf("\"level\":\"LOG\""),
            )

            metricsStore.verifyHostMetricsShipped(deployment, server)

            val connections = "${PostgresqlStandaloneService.METRIC_PREFIX}numbackends"
            metricsStore.verifyServiceMetricsShipped(
                deployment,
                server,
                series =
                    listOf(
                        connections,
                        "${PostgresqlStandaloneService.METRIC_PREFIX}xact_commit",
                        "${PostgresqlStandaloneService.METRIC_PREFIX}blks_hit",
                        "${PostgresqlStandaloneService.METRIC_PREFIX}tup_fetched",
                    ),
            )

            metricsStore
                .labelValues(connections, server, "datname")
                .shouldContain(PostgresqlStandaloneService.MAINTENANCE_DATABASE)
        }

        private fun endpoint(
            api: ApiClient,
            service: JsonNode,
        ): JsonNode =
            api
                .get("/api/v1/services/postgresql-standalone/${service["id"].asText()}")
                .successful()
                .json()["endpoints"]
                .single()

        private fun credentials(
            api: ApiClient,
            service: JsonNode,
        ): JsonNode =
            api
                .get("/api/v1/services/postgresql-standalone/${service["id"].asText()}/credentials")
                .successful()
                .json()
                .single()

        private fun backups(
            api: ApiClient,
            service: JsonNode,
            deployed: Deployed,
        ): BackupsView {
            val environment =
                deployed.deployment.environment.id.uuid
                    .toString()
            val path = "/api/v1/services/postgresql-standalone/${service["id"].asText()}/backups/$environment"

            val entry = api.post("$path/refresh", emptyMap<String, Any>()).successful().json()

            val backups =
                api
                    .get("$path?pageSize=200")
                    .successful()
                    .json()["items"]
                    .toList()

            return BackupsView(
                reachable = !entry["error"].asBoolean(),
                ok =
                    entry
                        .get("status")
                        ?.takeIf { !it.isNull }
                        ?.get("code")
                        ?.asInt() == 0,
                backups = backups,
            )
        }

        private data class BackupsView(
            val reachable: Boolean,
            val ok: Boolean,
            val backups: List<JsonNode>,
        )

        private fun awaitFirstBackup(
            api: ApiClient,
            service: JsonNode,
            deployed: Deployed,
        ): BackupsView =
            await
                .atMost(ofMinutes(10))
                .pollInterval(ofSeconds(15))
                .until({ backups(api, service, deployed) }, { it.reachable && it.ok && it.backups.isNotEmpty() })

        private fun takeBackup(deployed: Deployed) {
            val access = servers.sshAccess(deployed.server).shouldNotBeNull()
            val stanza = ModelConstants.postgresInstanceResourceName(deployed.deployment)

            SSHClient(
                access.host,
                SSHKeyUtils.loadKey(access.privateKey),
                HostVerification.Pinned(access.hostPublicKey),
                username = access.user,
            ).use { ssh ->
                val result =
                    ssh.command("sudo -n -u postgres pgbackrest --stanza=$stanza --type=incr backup", 10.minutes)
                withClue("the backup said: ${result.stdErr}") { result.exitCode shouldBe 0 }
            }
        }

        private fun machineName(deployed: Deployed) =
            ModelConstants.serverResourceName(
                deployed.deployment.environment,
                deployed.deployment.server.shouldNotBeNull(),
            )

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
