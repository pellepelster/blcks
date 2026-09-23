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

/**
 * The postgresql-standalone path on the libvirt provider: a service is created with a version, the
 * deployment boots a domain, the `postgres_standalone` role installs the instance, and the test
 * connects to it. Run with `mise dev:controller:test:integration:libvirt:postgresql`.
 *
 * Tagged `integration`: it needs qemu and the local stack up (`mise env:local:clean-start`), which
 * holds the log store the deployment ships to. It also needs an aws account for the backup
 * repository; without one every test here is skipped.
 */
@ActiveProfiles(TEST_PROFILE)
@SpringBootTest(
    classes = [BackendServiceTestConfiguration::class],
    // fixed but free: the server is told where to post its ansible events before the context
    // exists, so the port cannot be discovered afterwards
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
        // read directly: the writer's key is on no api - see [awaitBackupRepository]
        private val secretService: SecretService,
        // what the server reported of the packages it has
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
            /** Claimed before the context starts, so the ansible events url can name it. */
            private val serverPort = LibVirtStack.freePort()

            /** Not the default, so the test proves the create decides the installed version. */
            private const val VERSION = 17

            /** What every instance writes once it is up; the record this test waits for. */
            private const val READY_MESSAGE = "ready to accept connections"

            /**
             * What a test writes before its instance goes and reads back after it returns: once
             * after the machine is destroyed and rebuilt, once after a delete and a new deployment.
             */
            private const val RESTORE_TABLE = "restore_marker"

            /** The databases the second test configures, with one user read on one, admin on the other. */
            private const val DATABASE = "orders"
            private const val OTHER_DATABASE = "invoices"
            private const val READER = "reporting"

            /** Where the takeout test restores its dump: a database of its own. */
            private const val RESTORED_DATABASE = "orders_restored"

            /** And where it runs the sql the dump renders to. */
            private const val SQL_DATABASE = "orders_sql"

            /** Scratch on the server, for handing the dump to the pg_restore that reads it. */
            private const val REMOTE_DUMP = "/tmp/takeout.dump"

            private const val REMOTE_SQL = "/tmp/takeout.sql"

            /** The cluster's own binaries, run as the user its `pg_hba.conf` takes by peer. */
            private const val AS_POSTGRES = "sudo -n -u postgres /usr/lib/postgresql/$VERSION/bin"

            private const val SOCKET = "--host=/var/run/postgresql --port=${PostgresqlStandaloneService.PORT}"

            @JvmStatic
            @DynamicPropertySource
            fun ports(registry: DynamicPropertyRegistry) {
                LibVirtStack.properties(registry, serverPort)
            }
        }

        /** The takeout test needs one to open an ssh session of its own. */
        private val servers = serverService

        private val libvirt = LibvirtWrapper()

        private val logStore = LogStoreClient(LibVirtStack.storeUrl)

        private val metricsStore = MetricsStoreClient(LibVirtStack.metricsStoreUrl)

        override val serverTypeName = "small"

        override fun seedProvider(admin: ApiClient) {
            admin.post("/api/v1/admin/providers/libvirt", mapOf("name" to LibVirtStack.PROVIDER)).successful()

            // gives every environment the bucket and writer a deployed instance backs up to
            BackupRepository.seedProvider(admin)
        }

        override fun seedServerTypes(admin: ApiClient) {
            LibVirtStack.serverTypes().forEach { admin.post("/api/v1/admin/server-types", it).successful() }
        }

        override fun machineExists(name: String) = libvirt.list().contains(name)

        /** A domain left behind keeps its disk image and name. */
        override fun destroyMachine(name: String) = libvirt.destroy(name)

        /** The tenant of the running test, whose object storage goes when the test is over. */
        private var tenantUnderTest: String? = null

        /**
         * The resource id of that tenant, which every bucket of its environments carries - the one
         * from the registration as well as what [newEnvironment] adds. See
         * [BackupRepository.deleteObjectStorage], which reads the buckets back by that prefix.
         */
        private var tenantResourceIdUnderTest: String? = null

        /** Registers a tenant and remembers it, so [deleteTenantAndItsObjectStorage] finds it. */
        private fun registerTrackedTenant() =
            registerTenant().also {
                tenantUnderTest = it.tenant.name.name
                tenantResourceIdUnderTest = "${it.tenant.resourceId}"
            }

        /** Adds an environment to the tenant under test, whose bucket goes with the tenant's. */
        private fun newEnvironment(
            api: ApiClient,
            name: String,
        ) = createEnvironment(api, name)

        /**
         * Waits until [environment] holds the repository a deployment of this type needs, and
         * returns it. See [BackupRepository.awaitOn].
         */
        private fun awaitBackupRepository(environment: JsonNode) =
            environment.also {
                BackupRepository.awaitOn(secretService, EnvironmentId(UUID.fromString(it["id"].asText())))
            }

        /**
         * Runs after every test, passed or failed: a bucket left behind is paid for.
         *
         * The tenant goes first and the bucket second, and the delete of the tenant is waited for
         * rather than only asked for. See [BackupRepository.deleteTenantAndItsObjectStorage] for
         * what the bucket of a tenant that is still alive is read as.
         */
        @AfterEach
        fun deleteTenantAndItsObjectStorage() {
            val tenant = tenantUnderTest ?: return
            tenantUnderTest = null

            val resourceId = tenantResourceIdUnderTest ?: return
            tenantResourceIdUnderTest = null

            BackupRepository.deleteTenantAndItsObjectStorage(adminApi(), tenant, resourceId)
        }

        /**
         * The whole path and the way back, in an environment added through the api rather than the
         * one the registration made. An environment carries the server name, its cluster's secrets
         * and the bucket the repository lives in, so an added one has to carry all three.
         *
         * The delete takes the machine, so the deployment after it is a first deployment again: it
         * names a server type and brings a machine of its own. The instance comes up on that
         * machine with the data it held, because the stanza is the pair's and the repository stays
         * in the environment's bucket - the row written before the delete is in the final backup
         * the undeploy took, and the role restores it.
         */
        @Test
        fun `a postgresql-standalone service is deployed into an added environment, and again after the delete`() {
            assumeTrue(BackupRepository.CONFIGURED, BackupRepository.REQUIREMENT)

            val registered = registerTrackedTenant()
            val api = tenantApi(registered)

            seedProvider(adminApi())
            seedServerTypes(adminApi())

            // the name is all a tenant chooses; the registration's environment stays the default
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
            // the service holds what the create asked for, before anything is deployed
            service["version"].asInt() shouldBe VERSION
            service["port"].asInt() shouldBe PostgresqlStandaloneService.PORT
            service["superuser"].asText() shouldBe PostgresqlStandaloneService.SUPERUSER
            // nothing is deployed yet, so there is nowhere to reach it
            service["endpoints"].shouldBeEmpty()

            val deployed = deploy(api, registered.tenant, service, awaitBackupRepository(environment))

            // the deployment landed in the added environment, and its server is named by that
            // environment's resource id, which is what a provider is told
            deployed.deployment.environment.name.name shouldBe environmentName
            machineName(deployed) shouldContain deployed.deployment.environment.resourceId.id

            // the service reports the server its instance runs on, per environment
            val address = deployed.server.ipAddressV4.shouldNotBeNull()
            val endpoint = endpoint(api, service)
            endpoint["host"].asText() shouldBe address
            endpoint["environmentId"].asText() shouldBe
                deployed.deployment.environment.id.uuid
                    .toString()
            val password = credentials(api, service)["password"].asText()
            password.shouldNotBeBlank()

            // The role left a database behind: the instance answers, the superuser logs in with
            // this environment's password, and the cluster is the chosen major version.
            await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
                runCatching { connect(address, password).use { true } }.getOrDefault(false)
            }

            connect(address, password).use { connection ->
                connection.query("SELECT current_setting('is_superuser')") shouldBe "on"
                connection.query("SELECT current_setting('server_version_num')::int / 10000") shouldBe "$VERSION"
            }

            // and the controller reaches the same cluster over an ssh session and a forwarded
            // port, the way its health check does
            awaitDeploymentHealthy(deployed)

            // the role also makes the cluster recoverable: it creates the stanza and takes the
            // first backup at once, not at the nightly timer
            val backup = awaitFirstBackup(api, service, deployed).backups.first()
            backup["type"].asText() shouldBe "full"
            backup["error"].asBoolean() shouldBe false
            // smaller than what it read, because the repository is compressed
            backup["repositorySizeBytes"].asLong() shouldBeLessThan backup["databaseSizeBytes"].asLong()

            verifyShipped(deployed)

            // and the server reported one SBOM in each format, with its api secret
            verifySbomReported(deployed.server, serverSyftReportsRepository)

            // Written before the delete, so the final backup of the undeploy holds it. The
            // deployment below is what reads it back.
            val marker = randomName("marker")
            connect(address, password).use { connection ->
                connection.createStatement().use { statement ->
                    statement.execute("CREATE TABLE $RESTORE_TABLE (marker text)")
                    statement.execute("INSERT INTO $RESTORE_TABLE VALUES ('$marker')")
                    // the row has to be in the write-ahead log the backup reads, not in a buffer
                    statement.execute("CHECKPOINT")
                }
            }

            // Before the delete as well as after it, so a failure names the half it is in.
            api.verifyNoActivityLogErrors()

            deleteAndAwaitStopped(api, deployed, address, password)

            // And the way back. The delete took the machine, so this is a first deployment again:
            // it names a server type and brings a machine of its own, into the slot the pair kept.
            val redeployed = deploy(api, registered.tenant, service, environment)
            redeployed.server.id shouldNotBe deployed.server.id
            // a new machine under the name of the destroyed one: the name is made from the pair
            // and its slot, so it is free again once the machine it named is gone
            redeployed.server.name shouldBe deployed.server.name

            val redeployedAddress = redeployed.server.ipAddressV4.shouldNotBeNull()
            redeployedAddress shouldNotBe address

            // the endpoint follows the new deployment, and the pair kept the superuser password
            val redeployedEndpoint = endpoint(api, service)
            redeployedEndpoint["host"].asText() shouldBe redeployedAddress
            val redeployedPassword = credentials(api, service)["password"].asText()

            // the instance comes up again, at the version the service was created with
            await atMost ofMinutes(5) withPollInterval ofSeconds(5) until {
                runCatching { connect(redeployedAddress, redeployedPassword).use { true } }.getOrDefault(false)
            }

            connect(redeployedAddress, redeployedPassword).use { connection ->
                connection.query("SELECT current_setting('is_superuser')") shouldBe "on"
                connection.query("SELECT current_setting('server_version_num')::int / 10000") shouldBe "$VERSION"
            }

            // and it holds what the instance held before the delete: the role found the stanza of
            // the pair in the environment's repository and restored the final backup into a
            // cluster it did not initialise
            await atMost ofMinutes(10) withPollInterval ofSeconds(15) until {
                runCatching {
                    connect(redeployedAddress, redeployedPassword).use {
                        it.query("SELECT marker FROM $RESTORE_TABLE") == marker
                    }
                }.getOrDefault(false)
            }

            // the controller reaches the new machine the way its health check does
            awaitDeploymentHealthy(redeployed)

            // and the whole run, the delete in the middle of it included, is on the log without
            // a failure
            api.verifyNoActivityLogErrors()
        }

        /**
         * The server is gone - its domain and both disks - and what the instance held comes back
         * on the one that replaces it.
         *
         * The test rebuilds nothing: the server's diff finds no machine and makes one, the
         * deployment's apply runs the role, and the role restores the repository into a cluster it
         * did not initialise. The row written before the death proves the backup came back.
         */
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

            // the deployment's own backup; the data below is written after it
            awaitFirstBackup(api, service, deployed)

            val marker = randomName("marker")
            connect(address, password).use { connection ->
                connection.createStatement().use { statement ->
                    statement.execute("CREATE TABLE $RESTORE_TABLE (marker text)")
                    statement.execute("INSERT INTO $RESTORE_TABLE VALUES ('$marker')")
                    // the row has to be in the write-ahead log the backup reads, not in a buffer
                    statement.execute("CHECKPOINT")
                }
            }

            // a backup of the data, taken the way the server's own timer does
            takeBackup(deployed)
            // the restore below comes back from this one. Waited for, because the backup runs
            // on the server and shows only once pgBackRest has written it.
            await
                .atMost(ofMinutes(3))
                .pollInterval(ofSeconds(15))
                .until({ backups(api, service, deployed).backups.size }, { it == 2 })

            // Here as well as at the end: what follows destroys the server on purpose, so this is
            // the reading the induced failure cannot reach.
            verifyShipped(deployed)
            api.verifyNoActivityLogErrors()

            val machine = machineName(deployed)
            withClue("the machine to destroy has to exist") { machineExists(machine) shouldBe true }

            // the domain and both its disks: nothing of the instance survives
            libvirt.destroy(machine)
            machineExists(machine) shouldBe false

            // the server's diff finds the machine missing, the deployment's apply follows, and
            // the restore happens inside the second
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

            // the row written before the death is on the replacement, by way of the repository
            await atMost ofMinutes(10) withPollInterval ofSeconds(15) until {
                runCatching {
                    connect(rebuilt, password).use { it.query("SELECT marker FROM $RESTORE_TABLE") == marker }
                }.getOrDefault(false)
            }

            deleteAndAwaitStopped(api, deployed, rebuilt, password)

            // The death in the middle is a loss the rebuild made good again, which is not a
            // failure - see [verifyNoActivityLogErrors]. Nothing else on this run may be one.
            api.verifyNoActivityLogErrors()
        }

        /**
         * The other half of what a deployment provisions: the role installs the cluster, then the
         * postgresql provisioners reach into it over an ssh tunnel and create what the service
         * says it holds. The last two blocks check the grants as what the user may do.
         */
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

            // configured before the deployment, so the version it pins is the one holding them
            val configured =
                api
                    .put(
                        "/api/v1/services/postgresql-standalone/${service["id"].asText()}",
                        mapOf(
                            "databases" to
                                listOf(
                                    mapOf("name" to DATABASE, "users" to listOf(mapOf("name" to READER, "read" to true))),
                                    // the same role again: created once, granted twice
                                    mapOf("name" to OTHER_DATABASE, "users" to listOf(mapOf("name" to READER, "admin" to true))),
                                ),
                        ),
                    ).successful()
                    .json()

            // the configuration is the service's, whatever it runs on
            configured["databases"].map { it["name"].asText() }.toSet() shouldBe setOf(DATABASE, OTHER_DATABASE)
            configured["databases"].flatMap { it["users"] }.map { it["name"].asText() }.toSet() shouldBe setOf(READER)

            val deployed = deploy(api, registered.tenant, service, awaitBackupRepository(defaultEnvironment(api)))
            val address = deployed.server.ipAddressV4.shouldNotBeNull()

            // the passwords belong to this environment's cluster, which the deployment made
            val credentials = credentials(api, service)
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

            // the table was created after the grant, so this checks the default privileges
            connect(address, readerPassword, user = READER, database = DATABASE).use { connection ->
                connection.query("SELECT count(*) FROM numbers") shouldBe "1"
                shouldThrow<SQLException> {
                    connection.createStatement().use { statement -> statement.execute("INSERT INTO numbers VALUES (2)") }
                }
            }

            // the same role in the other database, where it is admin: one grant per database
            connect(address, readerPassword, user = READER, database = OTHER_DATABASE).use { connection ->
                connection.createStatement().use { statement -> statement.execute("CREATE TABLE letters (letter TEXT)") }
            }

            verifyShipped(deployed)
            api.verifyNoActivityLogErrors()

            // A delete keeps the instance's data, so the databases and roles are neither dropped
            // nor reported as left behind.
            deleteAndAwaitStopped(api, deployed, address, superuserPassword)

            api.verifyNoActivityLogErrors()
        }

        /**
         * The takeout path: a deployed instance with a row in it is exported, the archive is
         * downloaded over the api, and the `pg_dump` output is read back two ways - as the sql it
         * renders to, run statement by statement, and as an archive restored into a database.
         */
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

            // the secrets of the cluster this environment got
            val credentials = credentials(api, service)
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

            // the download is the size the row promised
            archive.size.toLong() shouldBe finished["sizeBytes"].asLong()
            sha256(archive) shouldBe finished["sha256"].asText()

            val entries = entries(archive)
            entries.keys shouldContainAll setOf("takeout.json", "data/globals.sql", "data/$DATABASE.dump")

            val manifest = ObjectMapper().readTree(entries.getValue("takeout.json"))
            manifest["postgresVersion"].asInt() shouldBe VERSION
            manifest["serverVersion"].asText() shouldContain "PostgreSQL $VERSION"
            manifest["databases"].single()["name"].asText() shouldBe DATABASE
            manifest["databases"].single()["dumpBytes"].asLong() shouldBe entries.getValue("data/$DATABASE.dump").size.toLong()

            // pg_dumpall writes that last line last, so a broken stream cannot carry it
            val globals = String(entries.getValue("data/globals.sql"))
            globals shouldContain "CREATE ROLE"
            globals shouldContain DATABASE
            globals shouldContain "PostgreSQL database cluster dump complete"
            // an archive anyone with the link holds is no place for password hashes
            globals shouldNotContain "SCRAM-SHA-256"

            connect(address, superuserPassword).use { connection ->
                connection.createStatement().use {
                    it.execute("CREATE DATABASE $SQL_DATABASE")
                    it.execute("CREATE DATABASE $RESTORED_DATABASE")
                }
            }

            onMachine(deployed, entries.getValue("data/$DATABASE.dump")) { ssh ->
                // the dump as the sql that recreates it; identifiers are quoted as dumped
                val sql = ssh.execute("$AS_POSTGRES/pg_restore --file=- $REMOTE_DUMP")
                sql shouldContain "CREATE TABLE \"public\".\"numbers\""
                sql shouldContain "COPY \"public\".\"numbers\""
                sql shouldContain "PostgreSQL database dump complete"

                // valid sql, not sql-shaped text: ON_ERROR_STOP fails on the first bad statement
                ssh.execute("$AS_POSTGRES/pg_restore --file=$REMOTE_SQL $REMOTE_DUMP")
                ssh.execute(
                    "$AS_POSTGRES/psql $SOCKET --dbname=$SQL_DATABASE --set=ON_ERROR_STOP=1 --quiet --file=$REMOTE_SQL",
                )

                // and it restores as an archive, the way a tenant restores it
                ssh.execute("$AS_POSTGRES/pg_restore $SOCKET --dbname=$RESTORED_DATABASE --exit-on-error $REMOTE_DUMP")
            }

            // the row is there, both ways round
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

        /**
         * The delete, the way the console asks for it: the instance is stopped and disabled, so it
         * accepts no connection. The role takes a last backup and keeps the data directory, and
         * the machine that holds it is destroyed after the deployment is deleted.
         */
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

        /**
         * Hands [block] a session on the server the archive came from, with [dump] put back on it,
         * so the same `pg_dump` build reads it.
         *
         * The upload carries the local file's mode, and a temporary file is private to its owner,
         * so without the chmod the postgres user could not read it.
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
         * What this type's deployment shipped, in the two stores.
         *
         * A PostgreSQL instance writes to its own log file, not the journal, so the record waited
         * for is the cluster saying it is up. The level arrives as a field, because the shipper
         * read the json document postgres wrote.
         *
         * The readings are the instance's as well as the server's; without the exporter's, the
         * metrics tab would show nothing of the database.
         */
        private fun verifyShipped(deployed: Deployed) {
            val deployment = deployed.deployment
            val server = deployed.server

            logStore.verifyLogsShipped(
                deployment,
                server,
                // the unit is named for the instance: tenant, environment and service
                unit = "postgresql@$VERSION-${ModelConstants.postgresInstanceResourceName(deployment)}.service",
                matching = { it.contains(READY_MESSAGE) },
                // postgres' ordinary severity, arriving as a field rather than as text
                alsoContains = listOf("\"level\":\"LOG\""),
            )

            metricsStore.verifyHostMetricsShipped(deployment, server)

            val connections = "${PostgresqlStandaloneService.METRIC_PREFIX}numbackends"
            metricsStore.verifyServiceMetricsShipped(
                deployment,
                server,
                // what the type's own charts ask for: connections, transactions, cache, rows
                series =
                    listOf(
                        connections,
                        "${PostgresqlStandaloneService.METRIC_PREFIX}xact_commit",
                        "${PostgresqlStandaloneService.METRIC_PREFIX}blks_hit",
                        "${PostgresqlStandaloneService.METRIC_PREFIX}tup_fetched",
                    ),
            )

            // readings are per database, one line each on the connections chart
            metricsStore
                .labelValues(connections, server, "datname")
                .shouldContain(PostgresqlStandaloneService.MAINTENANCE_DATABASE)
        }

        /** Where the instance of the environment it runs in is reached. Holds no secrets. */
        private fun endpoint(
            api: ApiClient,
            service: JsonNode,
        ): JsonNode =
            api
                .get("/api/v1/services/postgresql-standalone/${service["id"].asText()}")
                .successful()
                .json()["endpoints"]
                .single()

        /**
         * The secrets of the cluster of the environment it runs in. The passwords belong to the
         * service/environment pair, so they exist only once a deployment has made it.
         */
        private fun credentials(
            api: ApiClient,
            service: JsonNode,
        ): JsonNode =
            api
                .get("/api/v1/services/postgresql-standalone/${service["id"].asText()}/credentials")
                .successful()
                .json()
                .single()

        /**
         * What the api says is in the instance's repository, for the environment it runs in.
         *
         * Reads through the refresh, because the endpoint keeps a reading for five minutes and a
         * backup taken now would not show before that.
         */
        private fun backups(
            api: ApiClient,
            service: JsonNode,
            deployed: Deployed,
        ): BackupsView {
            val environment =
                deployed.deployment.environment.id.uuid
                    .toString()
            val path = "/api/v1/services/postgresql-standalone/${service["id"].asText()}/backups/$environment"

            // the summary entry of the environment, read again from the server
            val entry = api.post("$path/refresh", emptyMap<String, Any>()).successful().json()

            // the backups are their own page; the summary only counts them
            val backups =
                api
                    .get("$path?pageSize=200")
                    .successful()
                    .json()["items"]
                    .toList()

            return BackupsView(
                // the value of the flag, not its presence: `error` is non-null on the response
                reachable = !entry["error"].asBoolean(),
                // code 0 is a repository in order; see PostgresqlBackupStatusResponse
                ok =
                    entry
                        .get("status")
                        ?.takeIf { !it.isNull }
                        ?.get("code")
                        ?.asInt() == 0,
                backups = backups,
            )
        }

        /** The answer of the backups endpoint for one environment, as far as these tests read it. */
        private data class BackupsView(
            /** True when the environment's instance answered at all. */
            val reachable: Boolean,
            /** True when pgBackRest reports the repository as being in order. */
            val ok: Boolean,
            val backups: List<JsonNode>,
        )

        /** Waits until the repository holds a backup: the first one, which the deployment takes. */
        private fun awaitFirstBackup(
            api: ApiClient,
            service: JsonNode,
            deployed: Deployed,
        ): BackupsView =
            await
                .atMost(ofMinutes(10))
                .pollInterval(ofSeconds(15))
                .until({ backups(api, service, deployed) }, { it.reachable && it.ok && it.backups.isNotEmpty() })

        /**
         * Takes a backup now, the way the server's own timer does: as the postgres user, into the
         * same repository. The timers run at 02:00 and 02:30, which a test cannot wait for.
         */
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

        /** What the server is called at its provider: resource ids, not the readable name. */
        private fun machineName(deployed: Deployed) =
            ModelConstants.serverResourceName(
                deployed.deployment.environment,
                deployed.deployment.server.shouldNotBeNull(),
            )

        /** A connection to the deployed instance, without tls, as a client on its network reaches it. */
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
