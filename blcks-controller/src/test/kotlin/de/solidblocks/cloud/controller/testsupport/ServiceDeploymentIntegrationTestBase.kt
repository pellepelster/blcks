package de.solidblocks.cloud.controller.testsupport

import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.fasterxml.jackson.databind.JsonNode
import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.model.ModelConstants.serverName
import de.solidblocks.cloud.model.ModelConstants.serverResourceName
import de.solidblocks.cloud.model.ansible.AnsibleEventsRepository
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.cloud.model.syft.ServerSyftReportsRepository
import de.solidblocks.cloud.model.syft.SyftReportType
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.keycloak.KeycloakManager
import de.solidblocks.provisioner.ansible.AnsibleRolesProvisioner
import de.solidblocks.ssh.HostVerification
import de.solidblocks.ssh.SSHClient
import de.solidblocks.ssh.SSHKeyUtils
import de.solidblocks.ssh.ensureCommand
import de.solidblocks.syft.Sbom
import de.solidblocks.syft.SbomParser
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldContainAnyOf
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.until
import org.awaitility.kotlin.withPollInterval
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.slf4j.LoggerFactory
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Duration.ofMinutes
import java.time.Duration.ofSeconds
import java.util.UUID
import ch.qos.logback.classic.Logger as LogbackLogger

abstract class ServiceDeploymentIntegrationTestBase(
    private val port: Int,
    private val tenantService: TenantService,
    private val deploymentService: DeploymentService,
    private val serverService: ServerService,
    private val entityHealthService: EntityHealthService,
    private val ansibleEventsRepository: AnsibleEventsRepository,
    private val keycloakManager: KeycloakManager,
) {
    companion object {
        private val UNSETTLED = DeploymentStatus.IN_PROGRESS + DeploymentStatus.unknown

        @JvmStatic
        @DynamicPropertySource
        fun security(registry: DynamicPropertyRegistry) {
            registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri") { IntegrationAuth.jwkSetUri() }
            registry.add("solidblocks.admin.token") { IntegrationAuth.ADMIN_TOKEN }
        }

        fun baseAddress(port: Int) = "localhost:$port"

        private const val ISSUER = "http://localhost:8081/realms/blcks"

        private const val CLIENT_ID = "blcks-frontend"

        const val CLI_CLIENT_ID = "blcks-cli"
    }

    protected abstract val serverTypeName: String

    protected open val rolloutTimeout: Duration = ofMinutes(15)

    protected abstract fun seedProvider(admin: ApiClient)

    protected abstract fun seedServerTypes(admin: ApiClient)

    protected abstract fun machineExists(name: String): Boolean

    protected abstract fun destroyMachine(name: String)

    protected open fun destroyDeploymentResources(deployment: DeploymentEntity) {
    }

    private val createdServers = linkedSetOf<String>()

    private val createdDeployments = mutableListOf<DeploymentEntity>()

    private val ansibleLog = ListAppender<ILoggingEvent>()

    private fun baseUrl() = "http://localhost:$port"

    protected fun adminApi() = ApiClient(baseUrl(), "Admin ${IntegrationAuth.ADMIN_TOKEN}")

    protected fun tenantApi(registered: RegisteredTenant): ApiClient = ApiClient(baseUrl()) { "Bearer ${tenantToken(registered)}" }

    protected fun tenantToken(
        registered: RegisteredTenant,
        clientId: String = CLIENT_ID,
    ): String = IntegrationAuth.tenantToken(registered.subject, registered.tenant.name.name, ISSUER, clientId)

    protected data class RegisteredTenant(
        val tenant: TenantEntity,
        val subject: String,
    )

    protected data class Deployed(
        val response: JsonNode,
        val deployment: DeploymentEntity,
        val server: BaseServerEntity,
    )

    protected fun registerTenant(): RegisteredTenant {
        val subject = keycloakManager.stubRegistration()

        val name = randomName("tenant")
        adminApi()
            .post(
                "/api/v1/admin/register",
                mapOf("name" to name, "email" to "$name@blcks.local", "password" to "password1-local"),
            ).successful()

        return RegisteredTenant(
            tenantService.getByName(TenantName(name), adminPermissions()).shouldNotBeNull(),
            subject,
        )
    }

    protected fun environments(api: ApiClient): List<JsonNode> =
        api
            .get("/api/v1/environments")
            .successful()
            .json()
            .toList()

    protected fun defaultEnvironment(api: ApiClient): JsonNode = environments(api).single { it["publicDefault"].asBoolean() }

    protected fun createEnvironment(
        api: ApiClient,
        name: String,
    ): JsonNode = api.post("/api/v1/environments", mapOf("name" to name)).successful().json()

    protected fun deploy(
        api: ApiClient,
        tenant: TenantEntity,
        service: JsonNode,
        environment: JsonNode = defaultEnvironment(api),
    ): Deployed {
        val serverType =
            api
                .get("/api/v1/server-types")
                .successful()
                .json()
                .single { it["name"].asText() == serverTypeName }
        val deployment =
            api
                .post(
                    "/api/v1/deployments",
                    mapOf(
                        "service" to service["id"].asText(),
                        "environment" to environment["id"].asText(),
                        "version" to null,
                        "serverType" to serverType["id"].asText(),
                    ),
                ).successful()
                .json()

        return awaitDeployed(api, tenant, service, environment, deployment)
    }

    protected fun awaitDeployed(
        api: ApiClient,
        tenant: TenantEntity,
        service: JsonNode,
        environment: JsonNode,
        deployment: JsonNode,
    ): Deployed {
        val serviceId = service["id"].asText()

        deployment["service"]["id"].asText() shouldBe serviceId
        deployment["environment"]["id"].asText() shouldBe environment["id"].asText()

        val server = deployment["server"].shouldNotBeNull()
        server["name"].asText() shouldBe
            serverName(
                TenantName(tenant.name.name),
                EnvironmentName(environment["name"].asText()),
                ServiceName(service["name"].asText()),
            )

        val deploymentEntity =
            deploymentService
                .get(DeploymentId(UUID.fromString(deployment["id"].asText())), adminPermissions())
                .shouldNotBeNull()
        val machineName =
            serverResourceName(
                deploymentEntity.environment,
                deploymentEntity.server.shouldNotBeNull(),
            )
        createdServers.add(machineName)
        createdDeployments.add(deploymentEntity)

        await atMost ofMinutes(5) withPollInterval ofSeconds(5) until {
            machineExists(machineName)
        }

        val settled =
            await
                .atMost(rolloutTimeout)
                .pollInterval(ofSeconds(10))
                .until({ deploymentStatus(api, deployment) }, { it !in UNSETTLED })

        settled shouldBe DeploymentStatus.idle

        val recap = ansibleRecap(machineName).shouldNotBeNull()
        recap shouldContain "unreachable=0"
        recap shouldContain "failed=0"

        val provisioned =
            serverService
                .get(ServerId(UUID.fromString(server["id"].asText())), adminPermissions())
                .shouldNotBeNull()
                .server
        provisioned.ipAddressV4.shouldNotBeNull()

        await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
            entityHealthService.latest(provisioned.id)?.status == HealthStatus.healthy
        }

        val recorded = ansibleEventsRepository.list(DeploymentResourceId(deployment["resourceId"].asText()))
        recorded.shouldNotBeEmpty()
        recorded.map { it.provisionerRunResourceId }.toSet() shouldHaveSize 1
        recorded.map { it.event }.any { it.contains("play_start") } shouldBe true

        return Deployed(deployment, deploymentEntity, provisioned)
    }

    protected fun deleteDeployment(
        api: ApiClient,
        deployed: Deployed,
    ): JsonNode {
        val id = deployed.response["id"].asText()

        val requested = api.delete("/api/v1/deployments/$id").successful().json()
        requested.hasNonNull("deletionRequested") shouldBe true
        requested.hasNonNull("deleted") shouldBe false

        val deleted =
            await
                .atMost(ofMinutes(10))
                .pollInterval(ofSeconds(5))
                .until({ api.get("/api/v1/deployments/$id").successful().json() }, { it.hasNonNull("deleted") })

        val server = deployed.server.id.uuid
        await
            .atMost(ofMinutes(5))
            .pollInterval(ofSeconds(5))
            .until({ api.get("/api/v1/servers/$server").successful().json() }, { it.hasNonNull("deleted") })

        return deleted
    }

    protected fun awaitDeploymentHealthy(deployed: Deployed) {
        await atMost ofMinutes(3) withPollInterval ofSeconds(5) until {
            entityHealthService.latest(deployed.deployment.id)?.status == HealthStatus.healthy
        }
    }

    protected fun httpGet(
        url: String,
        accept: String? = null,
    ): HttpResponse<String> =
        HttpClient
            .newBuilder()
            .connectTimeout(ofSeconds(5))
            .build()
            .send(
                HttpRequest
                    .newBuilder(URI(url))
                    .timeout(ofSeconds(5))
                    .apply { accept?.let { header("Accept", it) } }
                    .build(),
                HttpResponse.BodyHandlers.ofString(),
            )

    private fun deploymentStatus(
        api: ApiClient,
        deployment: JsonNode,
    ) = DeploymentStatus.valueOf(
        api
            .get("/api/v1/deployments/${deployment["id"].asText()}")
            .successful()
            .json()["status"]
            .asText(),
    )

    private fun ansibleRecap(server: String): String? =
        runCatching { ansibleLog.list.toList() }
            .getOrDefault(emptyList())
            .map { it.formattedMessage }
            .lastOrNull { it.startsWith("[$server] ") && it.contains("unreachable=") && it.contains("failed=") }

    @BeforeEach
    fun captureAnsibleOutput() {
        ansibleLog.start()
        (LoggerFactory.getLogger(AnsibleRolesProvisioner::class.java) as LogbackLogger).addAppender(ansibleLog)
    }

    @AfterEach
    fun stopCapturingAnsibleOutput() {
        (LoggerFactory.getLogger(AnsibleRolesProvisioner::class.java) as LogbackLogger).detachAppender(ansibleLog)
        ansibleLog.stop()
    }

    @AfterEach
    fun destroyCreatedServers() {
        val names = createdServers.toList()
        createdServers.clear()
        val deployments = createdDeployments.toList()
        createdDeployments.clear()

        deployments.forEach { runCatching { destroyDeploymentResources(it) } }

        names.forEach { name ->
            if (machineExists(name)) {
                destroyMachine(name)
            }
        }
    }

    protected fun verifySbomReported(
        server: BaseServerEntity,
        serverSyftReportsRepository: ServerSyftReportsRepository,
    ) {
        val access = serverService.sshAccess(server).shouldNotBeNull()
        SSHClient(
            access.host,
            SSHKeyUtils.loadKey(access.privateKey),
            HostVerification.Pinned(access.hostPublicKey),
            username = access.user,
        ).use { it.ensureCommand("sudo systemctl start apt-daily-upgrade.service") }

        await atMost ofMinutes(5) withPollInterval ofSeconds(5) until {
            serverSyftReportsRepository.list(server.id).map { it.type }.toSet() ==
                setOf(SyftReportType.CYCLONEDX, SyftReportType.SPDX)
        }

        val reports = serverSyftReportsRepository.list(server.id).associateBy { it.type }

        val cycloneDx =
            SbomParser.parse(reports.getValue(SyftReportType.CYCLONEDX).report).shouldBeInstanceOf<Sbom.CycloneDx>()
        cycloneDx.bom.allComponents.map { it.name } shouldContainAnyOf listOf("bash", "dpkg")

        val spdx = SbomParser.parse(reports.getValue(SyftReportType.SPDX).report).shouldBeInstanceOf<Sbom.Spdx>()
        spdx.document.packages.map { it.name } shouldContainAnyOf listOf("bash", "dpkg")

        reports.values.forEach {
            val scanned = SbomParser.parse(it.report).timestamp.shouldNotBeNull()
            withClue(it.type) { Duration.between(it.reportCreated, scanned).abs() shouldBeLessThan ofSeconds(1) }
        }

        withClue("the two formats of one scan") {
            Duration
                .between(
                    reports.getValue(SyftReportType.CYCLONEDX).reportCreated,
                    reports.getValue(SyftReportType.SPDX).reportCreated,
                ).abs() shouldBeLessThan ofSeconds(5)
        }
    }

    protected fun serverType(
        name: String,
        provider: String,
        cpus: Int,
        memory: Int,
        diskSize: Int,
        diskType: String,
    ): Map<String, Any> =
        mapOf("name" to name, "provider" to provider, "cpus" to cpus, "memory" to memory, "diskSize" to diskSize, "diskType" to diskType)
}
