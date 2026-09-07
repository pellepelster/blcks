package de.solidblocks.cloud.controller.services.javaspring

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.services.postgresqlstandalone.PostgresqlStandaloneService.Companion.CONNECTION_GROUP
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.testsupport.ApiClient
import de.solidblocks.cloud.controller.testsupport.BackupRepository
import de.solidblocks.cloud.controller.testsupport.LibVirtStack
import de.solidblocks.cloud.controller.testsupport.LogStoreClient
import de.solidblocks.cloud.controller.testsupport.MetricsStoreClient
import de.solidblocks.cloud.controller.testsupport.RealSecurityTestConfiguration
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import de.solidblocks.cloud.controller.testsupport.labelValues
import de.solidblocks.cloud.controller.testsupport.verifyHostMetricsShipped
import de.solidblocks.cloud.controller.testsupport.verifyLogsShipped
import de.solidblocks.cloud.controller.testsupport.verifyNoActivityLogErrors
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.ansible.AnsibleEventsRepository
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.cloud.model.syft.ServerSyftReportsRepository
import de.solidblocks.core.secret.SecretService
import de.solidblocks.infra.test.examples.JavaSpringExample
import de.solidblocks.keycloak.KeycloakManager
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import io.kotest.matchers.collections.shouldContain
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
import java.nio.file.Files
import java.sql.Connection
import java.sql.DriverManager
import java.time.Duration.ofMinutes
import java.time.Duration.ofSeconds
import java.util.Properties
import java.util.UUID
import de.solidblocks.cloud.controller.services.postgresqlstandalone.PostgresqlStandaloneService.Companion.PORT as POSTGRES_PORT

/**
 * The java-spring path on the libvirt provider: the domain is booted and upgraded for real on
 * this machine, so the server type is small on purpose. The local stack's VictoriaLogs is the
 * log store at the end of it, so the shipper the deployment installs is exercised too - the same
 * ground `JavaSpringServiceHetznerIntegrationTest` covers against the dev stack, without leaving
 * this machine. `mise dev:controller:test:integration:libvirt` runs it.
 *
 * Tagged `integration` because it needs qemu, the local stack up (`mise env:local:clean-start`)
 * and the example archive built (`./gradlew dist` in the example).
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
class JavaSpringServiceLibVirtIntegrationTest
    @Autowired
    constructor(
        @param:LocalServerPort port: Int,
        tenantService: TenantService,
        deploymentService: DeploymentService,
        serverService: ServerService,
        entityHealthService: EntityHealthService,
        ansibleEventsRepository: AnsibleEventsRepository,
        keycloakManager: KeycloakManager,
        // read directly, because the bucket writer's key an environment's apply stores is not on
        // any api - see [BackupRepository.awaitOn]
        private val secretService: SecretService,
        // what the machine reported of the packages it has, read back where it was filed
        private val serverSyftReportsRepository: ServerSyftReportsRepository,
    ) : JavaSpringServiceIntegrationTestBase(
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
             * What the example expects to be linked to: the instance's name is the middle of every
             * variable it reads, and the database is the one it connects to.
             */
            private const val DATABASE_SERVICE = "database1"
            private const val DATABASE = "hello-world"

            private const val POSTGRES_VERSION = 17

            /** The table the example keeps its visits in, which its report names. */
            private const val VISITS_TABLE = "visits"

            @JvmStatic
            @DynamicPropertySource
            fun ports(registry: DynamicPropertyRegistry) {
                LibVirtStack.properties(registry, serverPort)
            }
        }

        private val libvirt = LibvirtWrapper()

        private val logStore = LogStoreClient(LibVirtStack.storeUrl)

        private val metricsStore = MetricsStoreClient(LibVirtStack.metricsStoreUrl)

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

        /**
         * The tenant whose environment was given object storage, or null for a test that needed
         * none - only the one deploying a database registers an aws provider.
         */
        private var tenantWithObjectStorage: String? = null

        /**
         * Runs after every test, passed or failed: an environment gets a bucket while an object
         * storage provider is registered, and a bucket left behind is paid for.
         *
         * The tenant goes first and the bucket second: the environment's diff runs every few
         * seconds under test and re-creates a bucket that is missing, so deleting one under a live
         * environment deletes nothing for longer than a moment.
         */
        @AfterEach
        fun deleteTenantAndItsObjectStorage() {
            val tenant = tenantWithObjectStorage ?: return
            tenantWithObjectStorage = null

            runCatching { adminApi().delete("/api/v1/admin/tenants/$tenant") }

            // only the default environment: this test adds none of its own
            BackupRepository.deleteObjectStorage(tenant, listOf(ModelConstants.DEFAULT_ENVIRONMENT_NAME))
        }

        /**
         * The whole setup the example is written for: a postgres instance holding the database it
         * expects, an application linked to it, and the visit count it keeps in there.
         *
         * The database goes up first - a link is resolved when the application's roles are
         * applied, so the instance has to be deployed and reachable by then. The application is
         * then handed the connection and the database's own admin user, and nothing about either
         * is typed into its configuration: the variable names come from the link, and the example
         * reads exactly those.
         *
         * The count is the point. It is not a counter in the process: the rows are in the
         * database, so it keeps rising across calls, and the instance can be asked how many
         * visits it holds.
         */
        @Test
        fun `an application linked to a database keeps its visits in it`() {
            // the linked database is a postgresql-standalone instance, and one of those always
            // backs up - so this test needs the object storage its repository lives in
            assumeTrue(BackupRepository.CONFIGURED, BackupRepository.REQUIREMENT)

            val registered = registerTenant()
            tenantWithObjectStorage = registered.tenant.name.name
            val api = tenantApi(registered)

            seedProvider(adminApi())
            // not in seedProvider: the java-spring service the base deploys backs up to nothing,
            // and an environment given a bucket it never writes to is one to pay for and clean up
            BackupRepository.seedProvider(adminApi())
            seedServerTypes(adminApi())

            // the example reads BLCKS_DATABASE1_*, so the instance carries that name and the
            // database inside it is the one the example connects to
            val database =
                api
                    .post(
                        "/api/v1/services/postgresql-standalone",
                        mapOf("name" to DATABASE_SERVICE, "version" to POSTGRES_VERSION),
                    ).successful()
                    .json()

            val configured =
                api
                    .put(
                        "/api/v1/services/postgresql-standalone/${database["id"].asText()}",
                        mapOf("databases" to listOf(mapOf("name" to DATABASE))),
                    ).successful()
                    .json()

            // blcks made the database an admin user of its own, which is what the link hands over
            val stored = configured["databases"].single()
            stored["name"].asText() shouldBe DATABASE
            stored["adminUser"].asText() shouldBe "${DATABASE}_admin"

            val environment = defaultEnvironment(api)
            BackupRepository.awaitOn(secretService, EnvironmentId(UUID.fromString(environment["id"].asText())))

            val deployedDatabase = deploy(api, registered.tenant, database, environment)
            val databaseAddress = deployedDatabase.server.ipAddressV4.shouldNotBeNull()

            // The password belongs to the environment's own cluster rather than to the service, so
            // it exists only once a deployment has made that pair - which is why it is read here
            // and not beside the database that was configured above.
            val adminPassword =
                api
                    .get("/api/v1/services/postgresql-standalone/${database["id"].asText()}")
                    .successful()
                    .json()["endpoints"]
                    .single()["databases"]
                    .single()["adminPassword"]
                    .asText()
            adminPassword.shouldNotBeBlank()

            val service = api.post("/api/v1/services/java-spring", mapOf("name" to randomName("app"))).successful().json()
            val serviceId = service["id"].asText()

            val zip = JavaSpringExample.ensureBuilt().distZip
            val uploaded =
                api
                    .postFile(
                        "/api/v1/services/$serviceId/artifacts/${ArtifactType.JavaSpringJar.artifactName}",
                        partName = "file",
                        filename = "dist.zip",
                        contentType = "application/zip",
                        bytes = Files.readAllBytes(zip),
                    ).successful()
                    .json()

            // the artifact and the link in one version: the deployment pins both
            val linked =
                api
                    .put(
                        "/api/v1/services/java-spring/$serviceId",
                        mapOf(
                            "artifact" to uploaded["id"].asText(),
                            "links" to
                                listOf(
                                    mapOf(
                                        "service" to database["id"].asText(),
                                        "groups" to listOf(CONNECTION_GROUP, "database:$DATABASE"),
                                    ),
                                ),
                        ),
                    ).successful()
                    .json()
            linked["links"].single()["service"].asText() shouldBe database["id"].asText()

            val deployed = deploy(api, registered.tenant, service)
            val address = deployed.server.ipAddressV4.shouldNotBeNull()

            // spring only finishes booting once liquibase has created its table in the linked
            // database, so answering at all is already the connection having been made
            await atMost ofMinutes(3) withPollInterval ofSeconds(5) until {
                runCatching { httpGet("http://$address:8080/") }.getOrNull()?.statusCode() == 200
            }

            // the application reports the backend it got, and the database of the link is the one
            // it names - the example works this out from the datasource it was configured with
            val report = report(address)
            val storage = report["storage"]
            storage["kind"].asText() shouldBe "database"
            storage["details"]["database"].asText() shouldBe DATABASE

            // And it is this instance it keeps them in, rather than a database of some kind. The
            // example describes the datasource spring built, so the address, the port and the user
            // in it are the ones the link handed over: the machine the database was deployed onto
            // above, the port the type publishes, and the admin user blcks made for the database.
            // A backend that says it is neither persistent nor shared is the in-memory counter,
            // which is what the application falls back to when no link reached it.
            storage["name"].asText() shouldBe "PostgreSQL"
            storage["persistent"].asBoolean() shouldBe true
            storage["shared"].asBoolean() shouldBe true
            storage["details"]["host"].asText() shouldBe databaseAddress
            storage["details"]["port"].asText() shouldBe "$POSTGRES_PORT"
            storage["details"]["user"].asText() shouldBe "${DATABASE}_admin"
            // the table the count is read back out of at the end of this test
            storage["details"]["table"].asText() shouldBe VISITS_TABLE

            // the environment is part of that report, and the password the link handed over is
            // masked in it: this page has no authentication
            report["environment"]["link"].map { it["name"].asText() } shouldContain
                "BLCKS_DATABASE1_HELLO_WORLD_PASSWORD"
            report.toString() shouldNotContain adminPassword

            val first = visits(address)
            val second = visits(address)
            second shouldBe first + 1

            // and they are rows in the deployed instance, not a number in the application: the
            // database answers with the same count, reached with the credentials the link gave
            connect(databaseAddress, adminPassword).use { connection ->
                connection.query("SELECT count(*) FROM $VISITS_TABLE") shouldBe "$second"
            }

            verifyShipped(deployed.deployment, deployed.server)

            // and the machine reported what it has installed: one SBOM in each format, posted with
            // the api secret of its server after the machine installed its updates
            verifySbomReported(deployed.server, serverSyftReportsRepository)

            api.verifyNoActivityLogErrors()

            // The way back: the delete takes the application off its machine and the deployment
            // is history once it did. The database it was linked to is not the application's -
            // the link's data stays where the link put it, visits included.
            deleteDeployment(api, deployed)
            awaitApplicationGone(address)
            connect(databaseAddress, adminPassword).use { connection ->
                connection.query("SELECT count(*) FROM $VISITS_TABLE") shouldBe "$second"
            }
        }

        /** One visit, as the example reports it in the format this test asks for. */
        private fun visits(address: String): Long = report(address)["visited"].asLong()

        /** What the example answers a visit with: the count, its backend, and its environment. */
        private fun report(address: String): JsonNode =
            ObjectMapper().readTree(httpGet("http://$address:8080/", accept = "application/json").body())

        /** A connection to the linked database as its admin user, the way the example connects. */
        private fun connect(
            host: String,
            password: String,
        ): Connection {
            val properties =
                Properties().apply {
                    setProperty("user", "${DATABASE}_admin")
                    setProperty("password", password)
                    setProperty("sslmode", "disable")
                    setProperty("connectTimeout", "5")
                    setProperty("loginTimeout", "5")
                }
            return DriverManager.getConnection("jdbc:postgresql://$host:$POSTGRES_PORT/$DATABASE", properties)
        }

        private fun Connection.query(sql: String): String =
            createStatement().use { statement ->
                statement.executeQuery(sql).use { rs ->
                    rs.next()
                    rs.getString(1)
                }
            }

        /** Everything this provider's setup can verify once the application answers. */
        override fun verifyDeployed(
            api: ApiClient,
            deployment: DeploymentEntity,
            server: BaseServerEntity,
        ) {
            verifyShipped(deployment, server)
            api.verifyNoActivityLogErrors()
        }

        /**
         * What this type's rollout shipped, in the two stores: spring logged its start-up to the
         * journal of the unit the java_service role installed, and the shipper sampled the machine
         * beside it. The application keeps no exporter of its own, so the readings are the host's.
         */
        private fun verifyShipped(
            deployment: DeploymentEntity,
            server: BaseServerEntity,
        ) {
            logStore.verifyLogsShipped(
                deployment,
                server,
                // the unit the java_service role installs is named after the deployment, so it
                // carries the environment as well as the service
                unit = "${ModelConstants.serviceResourceName(deployment)}.service",
            )

            metricsStore.verifyHostMetricsShipped(deployment, server)

            // the storage roots are what the filesystem series are about, which is what says a
            // machine is filling up
            metricsStore.labelValues("host_filesystem_free_bytes", server, "mountpoint").shouldContain("/")
        }
    }
