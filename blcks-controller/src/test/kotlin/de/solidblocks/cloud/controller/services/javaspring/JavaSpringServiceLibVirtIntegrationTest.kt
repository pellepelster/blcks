package de.solidblocks.cloud.controller.services.javaspring

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServiceResourceId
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
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.ansible.AnsibleEventsRepository
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.core.secret.SecretService
import de.solidblocks.infra.test.examples.JavaSpringExample
import de.solidblocks.keycloak.KeycloakManager
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import de.solidblocks.victorialogs.LogsTenant
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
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

            @JvmStatic
            @DynamicPropertySource
            fun ports(registry: DynamicPropertyRegistry) {
                LibVirtStack.properties(registry, serverPort, ansibleEventsUrl(serverPort))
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
                    .json()["connections"]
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

            val address = deploy(api, registered.tenant, service).server.ipAddressV4.shouldNotBeNull()

            // spring only finishes booting once liquibase has created its table in the linked
            // database, so answering at all is already the connection having been made
            await atMost ofMinutes(3) withPollInterval ofSeconds(5) until {
                runCatching { httpGet("http://$address:8080/") }.getOrNull()?.statusCode() == 200
            }

            // the application reports the backend it got, and the database of the link is the one
            // it names - the example works this out from the datasource it was configured with
            val report = report(address)
            report["storage"]["kind"].asText() shouldBe "database"
            report["storage"]["details"]["database"].asText() shouldBe DATABASE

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
                connection.query("SELECT count(*) FROM visits") shouldBe "$second"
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

        /**
         * The vector_service role shipped the application's journal: spring logged its start-up to
         * the unit's journal, the shipper wrote it over the bridge with the token the controller
         * minted for this machine, and the local stack's vmauth filed it under the tenant that
         * token names - not the root tenant, and not one the machine could have asked for. The
         * records carry the ids of everything that runs on the machine.
         */
        override fun verifyDeployed(
            deployment: DeploymentEntity,
            server: BaseServerEntity,
        ) {
            val serviceResourceId = deployment.service.resourceId
            val tenant = LogsTenant(deployment.service.resourceGroup.tenant.logsAccountId, deployment.environment.logsProjectId)

            await atMost ofMinutes(3) withPollInterval ofSeconds(10) until {
                queryLogs(serviceResourceId, tenant).isNotEmpty()
            }

            // the deployment log view reads this tenant and no other, so a record in root is a
            // record the view never shows
            queryLogs(serviceResourceId, LogsTenant.ROOT).shouldBeEmpty()

            verifyMetricsShipped(deployment, server)

            val records = queryLogs(serviceResourceId, tenant)
            records.shouldNotBeEmpty()
            // the unit the java_service role installs is named after the deployment, so it carries
            // the environment as well as the service; the label the records are read by does not
            val unit = "${ModelConstants.serviceResourceId(deployment)}.service"
            records.joinToString("\n").let { body ->
                body shouldContain "\"unit\":\"$unit\""
                body shouldContain "\"deployment_resource_id\":\"${deployment.resourceId.id}\""
                body shouldContain "\"server_resource_id\":\"${server.resourceId.id}\""
                body shouldContain "\"environment_resource_id\":\"${deployment.environment.resourceId.id}\""
                body shouldContain "\"tenant_resource_id\":\"${deployment.service.resourceGroup.tenant.resourceId.id}\""
            }
        }

        /**
         * The same machine's host metrics reached the metric store: the shipper sampled the host,
         * wrote over the bridge with the token the controller minted, and the store kept the
         * series.
         *
         * The tenant label is the point. The machine sets it itself, but vmauth replaces it with
         * the one the token names before the store ever sees it - so a series carrying this
         * deployment's tenant is a series the store filed there, not one a machine claimed.
         */
        private fun verifyMetricsShipped(
            deployment: DeploymentEntity,
            server: BaseServerEntity,
        ) {
            val byServer = """{server_resource_id="${server.resourceId.id}"}"""

            await atMost ofMinutes(3) withPollInterval ofSeconds(10) until {
                metricsStore.query("""host_memory_available_bytes$byServer""").isNotEmpty()
            }

            // what the machine is: how hot, how full, how much memory is left
            listOf("host_cpu_seconds_total", "host_memory_available_bytes", "host_filesystem_free_bytes").forEach {
                metricsStore.query("$it$byServer").shouldNotBeEmpty()
            }

            val series = metricsStore.query("""host_memory_available_bytes$byServer""").first()
            series["tenant_resource_id"] shouldBe deployment.service.resourceGroup.tenant.resourceId.id
            series["service_resource_id"] shouldBe deployment.service.resourceId.id
            series["deployment_resource_id"] shouldBe deployment.resourceId.id
            // and the storage roots are what the filesystem series are about, which is what says
            // a machine is filling up
            metricsStore
                .query("""host_filesystem_free_bytes$byServer""")
                .mapNotNull { it["mountpoint"] }
                .shouldContain("/")
        }

        /** The records of the service in [tenant]; the store's own port skips vmauth, so it is named here. */
        private fun queryLogs(
            serviceResourceId: ServiceResourceId,
            tenant: LogsTenant,
        ) = logStore.query("service_resource_id:\"$serviceResourceId\"", tenant)
    }
