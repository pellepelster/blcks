package de.solidblocks.cloud.controller.services.javaspring

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.services.postgresqlstandalone.PostgresqlStandaloneService.Companion.CONNECTION_GROUP
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.testsupport.ApiClient
import de.solidblocks.cloud.controller.testsupport.BackupRepository
import de.solidblocks.cloud.controller.testsupport.ServiceDeploymentIntegrationTestBase
import de.solidblocks.cloud.model.ansible.AnsibleEventsRepository
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.core.secret.SecretService
import de.solidblocks.infra.test.examples.JavaSpringExample
import de.solidblocks.keycloak.KeycloakManager
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotBeBlank
import io.kotest.matchers.string.shouldNotContain
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.until
import org.awaitility.kotlin.withPollInterval
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.time.Duration.ofMinutes
import java.time.Duration.ofSeconds
import java.util.Properties
import java.util.UUID
import de.solidblocks.cloud.controller.services.postgresqlstandalone.PostgresqlStandaloneService.Companion.PORT as POSTGRES_PORT

/**
 * Walks the whole java-spring path over http with the archive `contrib/examples/java-spring-wuphf`
 * produces: create the service, upload its distribution, select it and deploy it. The tenant, the
 * provider and the machine are [ServiceDeploymentIntegrationTestBase]'s, and what differs per
 * provider is the subclass's.
 *
 * The second path, [deployLinkedToDatabase], is the setup the example is written for: a postgres
 * instance beside the application, linked to it. The flow is one for every provider; what the link
 * hands over as the address of the instance is the provider's, see [linkedAddress].
 */
abstract class JavaSpringServiceIntegrationTestBase(
    port: Int,
    tenantService: TenantService,
    deploymentService: DeploymentService,
    serverService: ServerService,
    entityHealthService: EntityHealthService,
    ansibleEventsRepository: AnsibleEventsRepository,
    keycloakManager: KeycloakManager,
    // read directly: the bucket writer's key is on no api - see [BackupRepository.awaitOn]
    private val secretService: SecretService,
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
        /**
         * Built by the example's own gradle build, so it is a real distribution rather than a
         * hand-assembled zip - which is the point of uploading it here.
         */
        private fun exampleDistZip(): Path = JavaSpringExample.ensureBuilt().distZip

        /** What the example is linked to: its name is the middle of every variable it reads. */
        private const val DATABASE_SERVICE = "database1"

        /**
         * The database the example reads, which names the variables the link publishes for it:
         * `BLCKS_DATABASE1_WUPHF_*`. It has to stay the name in the example's `application.yml` -
         * another one leaves the example reading variables nothing sets, and it then fails to
         * start rather than failing this test where the name is stated.
         */
        private const val DATABASE = "wuphf"

        private const val POSTGRES_VERSION = 17

        /** The table the example keeps its visits in, which its report names. */
        private const val VISITS_TABLE = "visits"
    }

    /**
     * Runs once the application answers, for what only this provider's setup can verify. Takes the
     * tenant's client as well as the deployment, because a provider also verifies what the api
     * reports, the activity log included.
     */
    protected open fun verifyDeployed(
        api: ApiClient,
        deployment: DeploymentEntity,
        server: BaseServerEntity,
    ) {
    }

    /**
     * Runs once the delete took the application off its machine, for what only this provider's
     * setup can verify of the whole run - the activity log the tenant is shown, which now holds the
     * teardown as well as the rollout.
     */
    protected open fun verifyDeleted(api: ApiClient) {
    }

    /**
     * What this provider's setup pins on the service beside the distribution. Empty by default; a
     * provider whose [verifyDeployed] asserts what an exporter shipped turns that exporter on here,
     * because the deployment pins the configuration it is given and nothing enables it later.
     */
    protected open fun serviceConfiguration(): Map<String, Any> = emptyMap()

    /**
     * The address a link hands the application for [server], the machine the linked instance runs
     * on. A provider with a private network of ours gives the server an address on it, and that is
     * what the link publishes; one without gives the address the machine reported, on the network
     * of its host. Asserted, not derived: each provider states what it expects.
     */
    protected abstract fun linkedAddress(server: BaseServerEntity): String

    @Test
    fun `a java-spring service is created, given its distribution and deployed`() {
        val registered = registerTenant()
        val api = tenantApi(registered)

        seedProvider(adminApi())
        seedServerTypes(adminApi())

        val service = api.post("/api/v1/services/java-spring", mapOf("name" to randomName("app"))).successful().json()
        service["type"].asText() shouldBe "java-spring"
        val serviceId = service["id"].asText()

        val zip = exampleDistZip()
        val uploaded = uploadDistribution(api, serviceId, zip)
        uploaded["filename"].asText() shouldBe "java-spring-wuphf.zip"
        uploaded["generation"].asInt() shouldBe 1
        uploaded["sizeBytes"].asLong() shouldBe Files.size(zip)

        // selecting is what decides the bytes the service runs, and what validates them:
        // a distribution archive is accepted, so this is also the layout check
        val updated =
            api
                .put(
                    "/api/v1/services/java-spring/$serviceId",
                    mapOf("artifact" to uploaded["id"].asText()) + serviceConfiguration(),
                ).successful()
                .json()
        updated["artifact"].asText() shouldBe uploaded["id"].asText()

        val deployed = deploy(api, registered.tenant, service)

        // The point of the whole path: the uploaded distribution is not just on the machine,
        // it is running. The java_service role installed it under the service and started it,
        // so the example answers on its port - and it took a few seconds after the role
        // finished for spring to finish booting.
        val address = deployed.server.ipAddressV4.shouldNotBeNull()
        await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
            runCatching { httpGet("http://$address:8080/") }.getOrNull()?.statusCode() == 200
        }
        // Asked for as json: the page is what the example shows a person, and its wording is
        // the example's business rather than this test's.
        visits(address) shouldBeGreaterThan 0

        // And the controller reaches the same application the way its own health check does -
        // over an ssh session to the machine and a forwarded port, not over the address this
        // test dials directly.
        awaitDeploymentHealthy(deployed)

        verifyDeployed(api, deployed.deployment, deployed.server)

        // And the way back: the delete takes the application off the machine again, and the
        // deployment is history once it did.
        deleteDeployment(api, deployed)
        awaitApplicationGone(address)

        verifyDeleted(api)
    }

    /** The example's distribution, uploaded as the service's jar artifact. */
    private fun uploadDistribution(
        api: ApiClient,
        serviceId: String,
        zip: Path,
    ): JsonNode =
        api
            .postFile(
                "/api/v1/services/$serviceId/artifacts/${ArtifactType.JavaSpringJar.artifactName}",
                partName = "file",
                filename = "java-spring-wuphf.zip",
                contentType = "application/zip",
                bytes = Files.readAllBytes(zip),
            ).successful()
            .json()

    /**
     * The tenant whose environment got object storage, as the name the api deletes it by and the
     * resource id its buckets carry. Null for a test that needed none: only
     * [deployLinkedToDatabase] registers an aws provider.
     */
    private var tenantWithObjectStorage: Pair<String, String>? = null

    /**
     * Runs after every test, passed or failed: a bucket left behind is paid for.
     *
     * The tenant goes first and the bucket second, and the delete of the tenant is waited for
     * rather than only asked for. See [BackupRepository.deleteTenantAndItsObjectStorage] for what
     * the bucket of a tenant that is still alive is read as.
     */
    @AfterEach
    fun deleteTenantAndItsObjectStorage() {
        val (name, resourceId) = tenantWithObjectStorage ?: return
        tenantWithObjectStorage = null

        BackupRepository.deleteTenantAndItsObjectStorage(adminApi(), name, resourceId)
    }

    /** What [deployLinkedToDatabase] made: the instance, the application linked to it, and how this test reaches each. */
    protected data class LinkedToDatabase(
        /** The tenant's client, for what a provider asserts of the api afterwards. */
        val api: ApiClient,
        val database: Deployed,
        /** Where this test reaches the instance: the address the api reports for its server. */
        val databaseAddress: String,
        /** The password of the database's admin user, the one the link handed the application. */
        val adminPassword: String,
        val application: Deployed,
        /** Where this test reaches the application. */
        val address: String,
    )

    /**
     * The whole setup the example is written for: a postgres instance holding the database it
     * expects, an application linked to it, and the visit count it keeps there.
     *
     * The database goes up first, because a link is resolved when the application's roles are
     * applied. The application is then handed the endpoint and the database's admin user;
     * nothing of either is typed into its configuration, because the variable names come from
     * the link.
     *
     * The count is the point: the rows are in the database, not in the process, so the instance
     * can be asked how many visits it holds. Returns with both deployed and the count checked, so
     * a provider goes on to what only its setup can verify, and to [deleteApplicationLeavingDatabase].
     *
     * Skipped without an aws account: a postgresql-standalone instance always backs up, so this
     * needs object storage. The tenant it registers is deleted with its bucket after the test.
     */
    protected fun deployLinkedToDatabase(): LinkedToDatabase {
        assumeTrue(BackupRepository.CONFIGURED, BackupRepository.REQUIREMENT)

        val registered = registerTenant()
        tenantWithObjectStorage = registered.tenant.name.name to "${registered.tenant.resourceId}"
        val api = tenantApi(registered)

        seedProvider(adminApi())
        // not in seedProvider: the plain java-spring service backs up to nothing, and an unused
        // bucket is one to pay for and clean up
        BackupRepository.seedProvider(adminApi())
        seedServerTypes(adminApi())

        // the example reads BLCKS_DATABASE1_*, so the instance carries that name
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

        // The password belongs to the environment's cluster, not to the service, so it exists
        // only once a deployment has made that pair.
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

        val uploaded = uploadDistribution(api, serviceId, exampleDistZip())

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
                    ) + serviceConfiguration(),
                ).successful()
                .json()
        linked["links"].single()["service"].asText() shouldBe database["id"].asText()

        val deployed = deploy(api, registered.tenant, service)
        val address = deployed.server.ipAddressV4.shouldNotBeNull()

        // spring finishes booting only once liquibase created its table in the linked
        // database, so any answer proves the connection was made
        await atMost ofMinutes(3) withPollInterval ofSeconds(5) until {
            runCatching { httpGet("http://$address:8080/") }.getOrNull()?.statusCode() == 200
        }

        // the application reports the backend it got, worked out from its datasource
        val report = report(address)
        val storage = report["storage"]
        storage["kind"].asText() shouldBe "database"
        storage["details"]["database"].asText() shouldBe DATABASE

        // And it is this instance: the reported datasource carries the address, port and user
        // the link handed over. A backend that is neither persistent nor shared is the
        // in-memory counter the application falls back to when no link reached it.
        storage["name"].asText() shouldBe "PostgreSQL"
        storage["persistent"].asBoolean() shouldBe true
        storage["shared"].asBoolean() shouldBe true
        // the address is the provider's to say: a private one where the machines share a network
        // of ours, else the one the machine reported
        storage["details"]["host"].asText() shouldBe linkedAddress(deployedDatabase.server)
        storage["details"]["port"].asText() shouldBe "$POSTGRES_PORT"
        storage["details"]["user"].asText() shouldBe "${DATABASE}_admin"
        // the table the count is read back out of below
        storage["details"]["table"].asText() shouldBe VISITS_TABLE

        // the report names the environment, with the link's password masked: the page has no
        // authentication
        report["environment"]["link"].map { it["name"].asText() } shouldContain
            "BLCKS_DATABASE1_${DATABASE.uppercase().replace('-', '_')}_PASSWORD"
        report.toString() shouldNotContain adminPassword

        val first = visits(address)
        val second = visits(address)
        second shouldBe first + 1

        // rows in the deployed instance, not a number in the application: the database
        // answers with the same count, reached with the secrets the link gave
        connect(databaseAddress, adminPassword).use { connection ->
            connection.query("SELECT count(*) FROM $VISITS_TABLE") shouldBe "$second"
        }

        return LinkedToDatabase(api, deployedDatabase, databaseAddress, adminPassword, deployed, address)
    }

    /**
     * The delete takes the application off its server. The linked database is not the
     * application's, so its data stays, visits included.
     */
    protected fun deleteApplicationLeavingDatabase(linked: LinkedToDatabase) {
        // What the database holds when the delete starts, and not the count read before: the
        // health check asks the application for its root, which the example answers with a
        // visit of its own, so the count moves on for as long as the deployment is healthy.
        val beforeDelete =
            connect(linked.databaseAddress, linked.adminPassword).use { connection ->
                connection.query("SELECT count(*) FROM $VISITS_TABLE")
            }

        deleteDeployment(linked.api, linked.application)
        awaitApplicationGone(linked.address)
        connect(linked.databaseAddress, linked.adminPassword).use { connection ->
            connection.query("SELECT count(*) FROM $VISITS_TABLE") shouldBe beforeDelete
        }
    }

    /** One visit, as the example reports it in the format this test asks for. */
    protected fun visits(address: String): Long = report(address)["visited"].asLong()

    /** What the example answers a visit with: the count, its backend, and its environment. */
    protected fun report(address: String): JsonNode =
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
     * The application no longer answers on its port: the java_service role stopped its unit and
     * took it away, so the port is closed - a connection is refused, not answered with an error.
     */
    protected fun awaitApplicationGone(address: String) {
        await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
            runCatching { httpGet("http://$address:8080/") }.isFailure
        }
    }
}
