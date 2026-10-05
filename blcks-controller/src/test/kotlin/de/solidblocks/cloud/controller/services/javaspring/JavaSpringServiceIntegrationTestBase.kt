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

abstract class JavaSpringServiceIntegrationTestBase(
    port: Int,
    tenantService: TenantService,
    deploymentService: DeploymentService,
    serverService: ServerService,
    entityHealthService: EntityHealthService,
    ansibleEventsRepository: AnsibleEventsRepository,
    keycloakManager: KeycloakManager,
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
        private fun exampleDistZip(): Path = JavaSpringExample.ensureBuilt().distZip

        private const val DATABASE_SERVICE = "database1"

        private const val DATABASE = "wuphf"

        private const val POSTGRES_VERSION = 17

        private const val VISITS_TABLE = "visits"
    }

    protected open fun verifyDeployed(
        api: ApiClient,
        deployment: DeploymentEntity,
        server: BaseServerEntity,
    ) {
    }

    protected open fun verifyDeleted(api: ApiClient) {
    }

    protected open fun serviceConfiguration(): Map<String, Any> = emptyMap()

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

        val updated =
            api
                .put(
                    "/api/v1/services/java-spring/$serviceId",
                    mapOf("artifact" to uploaded["id"].asText()) + serviceConfiguration(),
                ).successful()
                .json()
        updated["artifact"].asText() shouldBe uploaded["id"].asText()

        val deployed = deploy(api, registered.tenant, service)

        val address = deployed.server.ipAddressV4.shouldNotBeNull()
        await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
            runCatching { httpGet("http://$address:8080/") }.getOrNull()?.statusCode() == 200
        }
        visits(address) shouldBeGreaterThan 0

        awaitDeploymentHealthy(deployed)

        verifyDeployed(api, deployed.deployment, deployed.server)

        deleteDeployment(api, deployed)
        awaitApplicationGone(address)

        verifyDeleted(api)
    }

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

    private var tenantWithObjectStorage: Pair<String, String>? = null

    @AfterEach
    fun deleteTenantAndItsObjectStorage() {
        val (name, resourceId) = tenantWithObjectStorage ?: return
        tenantWithObjectStorage = null

        BackupRepository.deleteTenantAndItsObjectStorage(adminApi(), name, resourceId)
    }

    protected data class LinkedToDatabase(
        val api: ApiClient,
        val database: Deployed,
        val databaseAddress: String,
        val adminPassword: String,
        val application: Deployed,
        val address: String,
    )

    protected fun deployLinkedToDatabase(): LinkedToDatabase {
        assumeTrue(BackupRepository.CONFIGURED, BackupRepository.REQUIREMENT)

        val registered = registerTenant()
        tenantWithObjectStorage = registered.tenant.name.name to "${registered.tenant.resourceId}"
        val api = tenantApi(registered)

        seedProvider(adminApi())
        BackupRepository.seedProvider(adminApi())
        seedServerTypes(adminApi())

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

        val stored = configured["databases"].single()
        stored["name"].asText() shouldBe DATABASE
        stored["adminUser"].asText() shouldBe "${DATABASE}_admin"

        val environment = defaultEnvironment(api)
        BackupRepository.awaitOn(secretService, EnvironmentId(UUID.fromString(environment["id"].asText())))

        val deployedDatabase = deploy(api, registered.tenant, database, environment)
        val databaseAddress = deployedDatabase.server.ipAddressV4.shouldNotBeNull()

        val adminPassword =
            api
                .get("/api/v1/services/postgresql-standalone/${database["id"].asText()}/credentials")
                .successful()
                .json()
                .single()["databases"]
                .single()["adminPassword"]
                .asText()
        adminPassword.shouldNotBeBlank()

        val service = api.post("/api/v1/services/java-spring", mapOf("name" to randomName("app"))).successful().json()
        val serviceId = service["id"].asText()

        val uploaded = uploadDistribution(api, serviceId, exampleDistZip())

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

        await atMost ofMinutes(3) withPollInterval ofSeconds(5) until {
            runCatching { httpGet("http://$address:8080/") }.getOrNull()?.statusCode() == 200
        }

        val report = report(address)
        val storage = report["storage"]
        storage["kind"].asText() shouldBe "database"
        storage["details"]["database"].asText() shouldBe DATABASE

        storage["name"].asText() shouldBe "PostgreSQL"
        storage["persistent"].asBoolean() shouldBe true
        storage["shared"].asBoolean() shouldBe true
        storage["details"]["host"].asText() shouldBe linkedAddress(deployedDatabase.server)
        storage["details"]["port"].asText() shouldBe "$POSTGRES_PORT"
        storage["details"]["user"].asText() shouldBe "${DATABASE}_admin"
        storage["details"]["table"].asText() shouldBe VISITS_TABLE

        report["environment"]["link"].map { it["name"].asText() } shouldContain
            "BLCKS_DATABASE1_${DATABASE.uppercase().replace('-', '_')}_PASSWORD"
        report.toString() shouldNotContain adminPassword

        val first = visits(address)
        val second = visits(address)
        second shouldBe first + 1

        connect(databaseAddress, adminPassword).use { connection ->
            connection.query("SELECT count(*) FROM $VISITS_TABLE") shouldBe "$second"
        }

        return LinkedToDatabase(api, deployedDatabase, databaseAddress, adminPassword, deployed, address)
    }

    protected fun deleteApplicationLeavingDatabase(linked: LinkedToDatabase) {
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

    protected fun visits(address: String): Long = report(address)["visited"].asLong()

    protected fun report(address: String): JsonNode =
        ObjectMapper().readTree(httpGet("http://$address:8080/", accept = "application/json").body())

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

    protected fun awaitApplicationGone(address: String) {
        await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
            runCatching { httpGet("http://$address:8080/") }.isFailure
        }
    }
}
