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
import de.solidblocks.cloud.controller.testsupport.MetricsStoreClient
import de.solidblocks.cloud.controller.testsupport.RealSecurityTestConfiguration
import de.solidblocks.cloud.controller.testsupport.ServiceDeploymentIntegrationTestBase
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.ansible.AnsibleEventsRepository
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.infra.test.aws.awsTestContext
import de.solidblocks.keycloak.KeycloakManager
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import de.solidblocks.ssh.HostVerification
import de.solidblocks.ssh.SSHClient
import de.solidblocks.ssh.SSHKeyUtils
import de.solidblocks.victorialogs.LogsTenant
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.longs.shouldBeLessThan
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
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
import java.util.zip.ZipInputStream
import kotlin.time.Duration.Companion.minutes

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
             * The account the environment's bucket and its writer are created in. A backup
             * repository is object storage, and there is none in the local stack - so the tests
             * that are about backups need a real one, and are skipped without it.
             *
             * The bucket is the environment's own (`<tenant>-<environment>`), named after a
             * tenant this test registers under a random name, so two runs never share one.
             */
            private val AWS_ACCESS_KEY_ID: String? = System.getenv("AWS_ACCESS_KEY_ID")

            private val AWS_SECRET_ACCESS_KEY: String? = System.getenv("AWS_SECRET_ACCESS_KEY")

            private val awsConfigured = !AWS_ACCESS_KEY_ID.isNullOrBlank() && !AWS_SECRET_ACCESS_KEY.isNullOrBlank()

            /** The provider name the environment's object storage is provisioned under. */
            private const val AWS_PROVIDER = "aws-test"

            /** What the restore test writes before the machine dies and reads after it is rebuilt. */
            private const val RESTORE_TABLE = "restore_marker"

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

        /**
         * What the environment's object storage left in the account, so a run does not pay for the
         * bucket it filled. The bucket and its writer are the environment's, created by the
         * environment's own apply, so the test deletes what it did not create - which is what
         * [de.solidblocks.infra.test.aws.AwsTestContext] is for.
         */
        private val awsResources = if (awsConfigured) awsTestContext() else null

        private val logStore = LogStoreClient(LibVirtStack.storeUrl)

        private val metricsStore = MetricsStoreClient(LibVirtStack.metricsStoreUrl)

        override val serverTypeName = "small"

        override fun seedProvider(admin: ApiClient) {
            admin.post("/api/v1/admin/providers/libvirt", mapOf("name" to LibVirtStack.PROVIDER)).successful()

            // Registering it is what gives every environment a bucket and a writer of its own,
            // which is what a deployed instance backs up to. Without an account the instances
            // deploy without backups, exactly as an installation with no object storage does.
            if (awsConfigured) {
                admin
                    .post(
                        "/api/v1/admin/providers/aws",
                        mapOf(
                            "name" to AWS_PROVIDER,
                            "accessKeyId" to AWS_ACCESS_KEY_ID,
                            "secretAccessKey" to AWS_SECRET_ACCESS_KEY,
                        ),
                    ).successful()
            }
        }

        override fun seedServerTypes(admin: ApiClient) {
            LibVirtStack.serverTypes().forEach { admin.post("/api/v1/admin/server-types", it).successful() }
        }

        override fun machineExists(name: String) = libvirt.list().contains(name)

        /** A domain left behind keeps its disk image and its name. */
        override fun destroyMachine(name: String) = libvirt.destroy(name)

        /** The tenant of the running test, whose object storage goes when the test is over. */
        private var tenantUnderTest: String? = null

        /**
         * Every environment of that tenant that got a bucket, by name. Seeded with the default one
         * the registration creates, and added to by [newEnvironment]: each environment has a
         * bucket of its own, so each one has to be cleaned up.
         */
        private val environmentsUnderTest = linkedSetOf<String>()

        /** Registers a tenant and remembers it, so [deleteTenantAndItsObjectStorage] finds it. */
        private fun registerTrackedTenant() =
            registerTenant().also {
                tenantUnderTest = it.tenant.name.name
                environmentsUnderTest.clear()
                environmentsUnderTest.add(ModelConstants.DEFAULT_ENVIRONMENT_NAME)
            }

        /** Adds an environment to the tenant under test and tracks the bucket it will get. */
        private fun newEnvironment(
            api: ApiClient,
            name: String,
        ) = createEnvironment(api, name).also { environmentsUnderTest.add(it["name"].asText()) }

        /**
         * Runs after every test, passed or failed: a bucket left behind is paid for, and every
         * environment gets one while an object storage provider is registered.
         *
         * The tenant goes first and the bucket second, in that order and not the other way round:
         * the environment's diff runs every few seconds under test, and it re-creates a bucket
         * that is missing - so deleting the bucket under a live environment deletes nothing for
         * longer than a moment. Removing the tenant takes its environment and its jobs with it.
         */
        @AfterEach
        fun deleteTenantAndItsObjectStorage() {
            val tenant = tenantUnderTest ?: return
            tenantUnderTest = null

            val environments = environmentsUnderTest.toList()
            environmentsUnderTest.clear()

            runCatching { adminApi().delete("/api/v1/admin/tenants/$tenant") }

            awsResources?.let { resources ->
                environments.forEach { environment ->
                    val bucket = "$tenant-$environment"
                    resources.trackBucket(bucket)
                    // one writer per bucket, and it carries the bucket's name
                    resources.trackIamUser(bucket)
                }
                resources.afterAll()
            }
        }

        /**
         * The whole path, and it does not run in the environment the tenant was registered with:
         * the environment is added through the api first, the way the console adds one, and the
         * instance is deployed into that. An environment carries the machine's name, its own
         * cluster's credentials and the bucket the repository lives in, so an added one has to
         * carry all three as much as the default one does.
         */
        @Test
        fun `a postgresql-standalone service is created with a version and deployed into an added environment`() {
            val registered = registerTrackedTenant()
            val api = tenantApi(registered)

            seedProvider(adminApi())
            seedServerTypes(adminApi())

            // the name is all a tenant chooses, and the added environment is not the default one:
            // the environment the registration made keeps that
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
            // what the create asked for is the service, and it is there before anything is
            // deployed; the credentials are not, because they belong to one environment's cluster
            service["version"].asInt() shouldBe VERSION
            service["port"].asInt() shouldBe PostgresqlStandaloneService.PORT
            service["superuser"].asText() shouldBe PostgresqlStandaloneService.SUPERUSER
            // nothing is deployed yet, so there is nowhere to reach it and no cluster to hold a
            // password
            service["connections"].shouldBeEmpty()

            val deployed = deploy(api, registered.tenant, service, environment)

            // the deployment landed in the added environment, and its machine is named after it
            deployed.deployment.environment.name.name shouldBe environmentName
            machineName(deployed) shouldContain environmentName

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

            // The role does not only install the cluster, it makes it recoverable: it creates the
            // stanza in the environment's bucket and takes the first backup there and then,
            // rather than leaving the instance with nothing until the nightly timer fires.
            if (awsConfigured) {
                val backup = awaitFirstBackup(api, service, deployed).backups.first()
                backup["type"].asText() shouldBe "full"
                backup["error"].asBoolean() shouldBe false
                // what it wrote is smaller than what it read: the repository is compressed
                backup["repositorySizeBytes"].asLong() shouldBeLessThan backup["databaseSizeBytes"].asLong()
            }

            verifyLogsShipped(deployed.deployment)
            verifyMetricsShipped(deployed.deployment, deployed.server)
        }

        /**
         * The reason a backup exists at all: the machine is gone - its domain and both its disks -
         * and what the instance held comes back on the machine that replaces it.
         *
         * Nothing in the test rebuilds anything. The server's own diff finds no machine at the
         * provider and makes one, the deployment's apply then runs the role on it, and the role
         * finds a cluster it did not initialise the last time and restores the repository into it.
         * The row this test writes before the machine dies is what proves it was the backup that
         * came back, and not a cluster that was merely re-created empty.
         */
        @Test
        fun `an instance whose machine is destroyed is rebuilt and restored from its backup`() {
            assumeTrue(awsConfigured, "needs AWS_ACCESS_KEY_ID and AWS_SECRET_ACCESS_KEY for the backup repository")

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

            val deployed = deploy(api, registered.tenant, service)
            val address = deployed.server.ipAddressV4.shouldNotBeNull()
            val password = connection(api, service)["password"].asText()

            await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
                runCatching { connect(address, password).use { true } }.getOrDefault(false)
            }

            // the first backup is the deployment's own; the data below is written after it, so a
            // restore of that one would not bring it back
            awaitFirstBackup(api, service, deployed)

            val marker = randomName("marker")
            connect(address, password).use { connection ->
                connection.createStatement().use { statement ->
                    statement.execute("CREATE TABLE $RESTORE_TABLE (marker text)")
                    statement.execute("INSERT INTO $RESTORE_TABLE VALUES ('$marker')")
                    // the row has to be in the write-ahead log the backup reads, not only in a
                    // buffer the machine takes to its grave
                    statement.execute("CHECKPOINT")
                }
            }

            // A backup of the data, taken the way the machine's own timer takes one - the hourly
            // one is too far off for a test, so this asks for it now.
            takeBackup(deployed)
            // The data has to be in a backup of its own, which is the one the restore below comes
            // back from. Waited for rather than read once: the endpoint answers with what the
            // machine said up to a minute ago, so the backup just taken is not in the first answer.
            await
                .atMost(ofMinutes(3))
                .pollInterval(ofSeconds(15))
                .until({ backups(api, service, deployed).backups.size }, { it == 2 })

            val machine = machineName(deployed)
            withClue("the machine to destroy has to exist") { machineExists(machine) shouldBe true }

            // the domain, its root disk and its data disk: nothing of the instance survives this
            libvirt.destroy(machine)
            machineExists(machine) shouldBe false

            // The server's diff runs on its own interval and finds the machine missing; the
            // deployment's apply follows once the new one answers. Both are slow, and the restore
            // of the repository happens inside the second.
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

            // The whole point: the row written before the machine died is on the machine that
            // replaced it, which it can only be by way of the repository.
            await atMost ofMinutes(10) withPollInterval ofSeconds(15) until {
                runCatching {
                    connect(rebuilt, password).use { it.query("SELECT marker FROM $RESTORE_TABLE") == marker }
                }.getOrDefault(false)
            }
        }

        /**
         * The other half of what a deployment provisions: the role installs the cluster, and the
         * postgresql provisioners then reach into it over an ssh tunnel and create what the
         * service says it holds. The point of the test is the last two blocks - the grant is not
         * a row somewhere, it is what the reporting user may and may not do.
         */
        @Test
        fun `the databases and users a service is configured with are created inside the instance`() {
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
         * The other half of what the shipper on the machine does: the readings, beside the records
         * [verifyLogsShipped] waits for.
         *
         * Two sets of series, and both have to be there. The machine's own - how hot, how full,
         * how much memory is left - are what the shared host charts are drawn from, and every type
         * has them. The instance's are the exporter's, scraped on the loopback by the same shipper
         * and labelled with the deployment that installed it; they are what this type's own charts
         * are drawn from (`PostgresqlStandaloneService.metricCharts`), and without them the
         * metrics tab of a postgresql service would show the machine and nothing of the database
         * running on it.
         */
        private fun verifyMetricsShipped(
            deployment: DeploymentEntity,
            server: BaseServerEntity,
        ) {
            val byServer = """{server_resource_id="${server.resourceId.id}"}"""

            await atMost ofMinutes(3) withPollInterval ofSeconds(10) until {
                metricsStore.query("host_memory_available_bytes$byServer").isNotEmpty()
            }

            listOf("host_cpu_seconds_total", "host_memory_available_bytes", "host_filesystem_free_bytes").forEach {
                withClue(it) { metricsStore.query("$it$byServer").shouldNotBeEmpty() }
            }

            // The instance's own readings take longer than the machine's: the exporter has to be
            // up, and the shipper has to have scraped it at least once.
            val connections = "${PostgresqlStandaloneService.METRIC_PREFIX}numbackends"
            await atMost ofMinutes(3) withPollInterval ofSeconds(10) until {
                metricsStore.query("$connections$byServer").isNotEmpty()
            }

            // what the type's own charts ask for: connections, transactions, cache, rows
            listOf(
                connections,
                "${PostgresqlStandaloneService.METRIC_PREFIX}xact_commit",
                "${PostgresqlStandaloneService.METRIC_PREFIX}blks_hit",
                "${PostgresqlStandaloneService.METRIC_PREFIX}tup_fetched",
            ).forEach { withClue(it) { metricsStore.query("$it$byServer").shouldNotBeEmpty() } }

            // A reading carries what it is of, which is what scopes a chart to one deployment -
            // and an instance's readings are per database, which is what the connections chart
            // draws a line each for.
            val series = metricsStore.query("$connections$byServer").first()
            series["tenant_resource_id"] shouldBe deployment.service.resourceGroup.tenant.resourceId.id
            series["service_resource_id"] shouldBe deployment.service.resourceId.id
            series["deployment_resource_id"] shouldBe deployment.resourceId.id
            metricsStore
                .query("$connections$byServer")
                .mapNotNull { it["datname"] }
                .shouldContain(PostgresqlStandaloneService.MAINTENANCE_DATABASE)
        }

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

        /** What the api says is in the instance's repository, for the environment it runs in. */
        private fun backups(
            api: ApiClient,
            service: JsonNode,
            deployed: Deployed,
        ): BackupsView {
            val environment =
                deployed.deployment.environment.id.uuid
                    .toString()
            // one entry per environment the service runs in, so the one this test deployed into
            // has to be picked out rather than assumed to be the only one
            val entry =
                api
                    .get("/api/v1/services/postgresql-standalone/${service["id"].asText()}/backups")
                    .successful()
                    .json()
                    .firstOrNull { it["environmentId"].asText() == environment }

            return BackupsView(
                // the value of the flag, not whether it is there: `error` is a non-null Boolean on
                // the response, so it is always present and reading it for presence made an
                // instance that answered look unreachable
                reachable = entry != null && !entry["error"].asBoolean(),
                // code 0 is a repository pgBackRest read and found in order; see
                // PostgresqlBackupStatusResponse for the rest
                ok =
                    entry
                        ?.get("status")
                        ?.takeIf { !it.isNull }
                        ?.get("code")
                        ?.asInt() == 0,
                backups = entry?.get("backups")?.toList() ?: emptyList(),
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

        /**
         * Waits until the repository holds a backup. The endpoint caches what the machine said for
         * a minute, so a backup taken now is seen within that; the wait is long enough for the
         * first one, which is taken by the deployment itself.
         */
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
         * Takes a backup now, the way the machine's own timer does - as the postgres user, on the
         * machine, into the same repository. The timers install a full at 02:00 and an incremental
         * at half past, neither of which a test can wait for.
         */
        private fun takeBackup(deployed: Deployed) {
            val access = servers.sshAccess(deployed.server).shouldNotBeNull()
            val stanza = ModelConstants.postgresInstanceId(deployed.deployment)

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

        /** What the machine is called at the provider, which is what a destroy and a rebuild use. */
        private fun machineName(deployed: Deployed) =
            ModelConstants.serverName(
                deployed.deployment.environment.tenant.name,
                deployed.deployment.environment.name,
                deployed.deployment.service.name,
            )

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
