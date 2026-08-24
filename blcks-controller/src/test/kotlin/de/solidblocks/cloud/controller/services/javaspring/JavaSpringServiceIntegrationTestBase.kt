package de.solidblocks.cloud.controller.services.javaspring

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
import de.solidblocks.cloud.controller.testsupport.ApiClient
import de.solidblocks.cloud.controller.testsupport.IntegrationAuth
import de.solidblocks.cloud.controller.testsupport.stubRegistration
import de.solidblocks.cloud.model.ModelConstants.serverName
import de.solidblocks.cloud.model.ansible.AnsibleEventsRepository
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.infra.test.examples.JavaSpringExample
import de.solidblocks.keycloak.KeycloakManager
import de.solidblocks.provisioner.ansible.AnsibleRolesProvisioner
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.until
import org.awaitility.kotlin.withPollInterval
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration.ofMinutes
import java.time.Duration.ofSeconds
import java.util.UUID
import ch.qos.logback.classic.Logger as LogbackLogger

/**
 * Walks the whole java-spring path over http, with the archive the example project in
 * `contrib/examples/java-spring` produces: register a tenant and seed a provider and its server
 * types the way `mise dev:seed` does, then create the service, upload its distribution, select it
 * and deploy it. What differs per provider - how the provider is seeded, how the machine is found
 * and destroyed, and what can be verified once the application runs - is left to the subclass.
 *
 * Every call goes through the real security chain - the admin calls with the admin token, the
 * tenant calls with a signed bearer token whose keys come from a local jwk set (see
 * [IntegrationAuth]). No keycloak is involved, and nothing about token validation is relaxed.
 *
 * The subclass carries the spring test annotations and claims its own port: two providers' tests
 * in one jvm are two contexts, and both would otherwise listen on the same one.
 */
abstract class JavaSpringServiceIntegrationTestBase(
    private val port: Int,
    private val tenantService: TenantService,
    private val deploymentService: DeploymentService,
    private val serverService: ServerService,
    private val entityHealthService: EntityHealthService,
    private val ansibleEventsRepository: AnsibleEventsRepository,
    // the stand-in from BackendServiceTestConfiguration; registering only has to get a
    // subject and a group id back, which is all of keycloak this path touches
    private val keycloakManager: KeycloakManager,
) {
    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun security(registry: DynamicPropertyRegistry) {
            // the only thing standing in for keycloak: where the decoder fetches its keys
            registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri") { IntegrationAuth.jwkSetUri() }
            registry.add("solidblocks.admin.token") { IntegrationAuth.ADMIN_TOKEN }
        }

        /**
         * Where the events go, for the port a subclass claimed. The callback plugin runs on the
         * control node - this machine, beside the test - not on the machine being provisioned, so
         * localhost is right; what the default gets wrong here is only the port.
         */
        fun ansibleEventsUrl(port: Int) = "http://localhost:$port/api/v1/ansible/events"

        /** Issuer and audience the real decoder enforces, from the same properties it reads. */
        private const val ISSUER = "http://localhost:8081/realms/blcks"

        private const val CLIENT_ID = "blcks-frontend"

        /**
         * Built by the example's own gradle build, so it is a real distribution rather than a
         * hand-assembled zip - which is the point of uploading it here.
         */
        private fun exampleDistZip(): Path = JavaSpringExample.ensureBuilt().distZip
    }

    /** The name of the server type the deployment lands on, seeded by [seedServerTypes]. */
    protected abstract val serverTypeName: String

    /** Registers the provider through the admin api, the way `mise dev:seed` does. */
    protected abstract fun seedProvider(admin: ApiClient)

    /** Registers the provider's server types, [serverTypeName] among them. */
    protected abstract fun seedServerTypes(admin: ApiClient)

    /** Whether the machine called [name] exists at the provider. */
    protected abstract fun machineExists(name: String): Boolean

    /** Removes the machine called [name] and whatever was created beside it. */
    protected abstract fun destroyMachine(name: String)

    /** Runs once the application answers, for what only this provider's setup can verify. */
    protected open fun verifyDeployed(
        deployment: DeploymentEntity,
        server: BaseServerEntity,
    ) {
    }

    /** Set as soon as the name is known, so cleanup runs even if the wait times out. */
    private var createdServer: String? = null

    /** Every line the ansible provisioner logged, the playbook's own output included. */
    private val ansibleLog = ListAppender<ILoggingEvent>()

    private fun baseUrl() = "http://localhost:$port"

    protected fun adminApi() = ApiClient(baseUrl(), "Admin ${IntegrationAuth.ADMIN_TOKEN}")

    /**
     * The converter resolves the user by the token's subject and checks that it belongs to the
     * tenant the groups name, so the token carries the very sub the tenant was registered with.
     */
    private fun tenantApi(registered: RegisteredTenant): ApiClient {
        val token = IntegrationAuth.tenantToken(registered.subject, registered.tenant.name.name, ISSUER, CLIENT_ID)
        return ApiClient(baseUrl(), "Bearer $token")
    }

    private data class RegisteredTenant(
        val tenant: TenantEntity,
        val subject: String,
    )

    @Test
    fun `a java-spring service is created, given its distribution and deployed`() {
        val registered = registerTenant()
        val tenant = registered.tenant
        val api = tenantApi(registered)

        seedProvider(adminApi())
        seedServerTypes(adminApi())

        // create the service
        val service = api.post("/api/v1/services/java-spring", mapOf("name" to randomName("app"))).successful().json()
        service["type"].asText() shouldBe "java-spring"
        val serviceId = service["id"].asText()

        // upload the distribution the example project builds
        val zip = exampleDistZip()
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
        uploaded["filename"].asText() shouldBe "dist.zip"
        uploaded["generation"].asInt() shouldBe 1
        uploaded["sizeBytes"].asLong() shouldBe Files.size(zip)

        // selecting is what decides the bytes the service runs, and what validates them:
        // a distribution archive is accepted, so this is also the layout check
        val updated =
            api
                .put("/api/v1/services/java-spring/$serviceId", mapOf("artifact" to uploaded["id"].asText()))
                .successful()
                .json()
        updated["artifact"].asText() shouldBe uploaded["id"].asText()

        // deploy it onto a server of the seeded type
        val environment =
            api
                .get("/api/v1/environments")
                .successful()
                .json()
                .single()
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
                        "service" to serviceId,
                        "environment" to environment["id"].asText(),
                        "version" to null,
                        "serverType" to serverType["id"].asText(),
                    ),
                ).successful()
                .json()

        deployment["service"]["id"].asText() shouldBe serviceId
        deployment["environment"]["id"].asText() shouldBe environment["id"].asText()

        // the deployment owns its server, named after the pair it belongs to
        val server = deployment["server"].shouldNotBeNull()
        val serverName = server["name"].asText()
        serverName shouldBe
            serverName(
                TenantName(tenant.name.name),
                EnvironmentName(environment["name"].asText()),
                ServiceName(service["name"].asText()),
            )

        // What the machine is called at its provider, from the one function that decides
        // that - the api reports the display name, which is a different string. Registered
        // for cleanup as soon as it is known, before the wait: the apply runs on its own
        // schedule, so a failure below can still leave a machine behind.
        val deploymentEntity =
            deploymentService
                .get(DeploymentId(UUID.fromString(deployment["id"].asText())), adminPermissions())
                .shouldNotBeNull()
        val machineName =
            serverName(deploymentEntity.environment.tenant.name, deploymentEntity.environment.name, deploymentEntity.service.name)
        createdServer = machineName

        // From here the jobs take over: the deployment's diff finds the machine missing at the
        // provider, schedules the apply, and the apply creates and boots it.

        await atMost ofMinutes(5) withPollInterval ofSeconds(5) until {
            machineExists(machineName)
        }

        // The machine existing is not the role having been applied: the common role still runs
        // over ssh afterwards, and it upgrades the whole system. Asserted on ansible's own
        // recap - the roles now diff against the recorded outcome of the previous run, but the
        // recap is the primary evidence and stays the thing this test waits for.
        await atMost ofMinutes(12) withPollInterval ofSeconds(10) until {
            ansibleRecap(machineName) != null
        }

        val recap = ansibleRecap(machineName).shouldNotBeNull()
        recap shouldContain "unreachable=0"
        recap shouldContain "failed=0"

        // The apply wrote the machine's address back to the server entity - which is where the
        // health check and everything else learns how to reach it.
        val provisioned =
            serverService
                .get(ServerId(UUID.fromString(server["id"].asText())), adminPermissions())
                .shouldNotBeNull()
                .server
        provisioned.ipAddressV4.shouldNotBeNull()

        // And with the address known the health check can reach the machine - per-server key,
        // the provider's login - which is the whole chain the write-back exists for.
        await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
            entityHealthService.latest(provisioned.id)?.status == HealthStatus.healthy
        }

        // The machine reported what it did back over the api, and the controller filed it: the
        // callback authenticated as the server, the metadata named this deployment, and one
        // run put everything under a single run id.
        val recorded = ansibleEventsRepository.list(DeploymentResourceId(deployment["resourceId"].asText()))
        recorded.shouldNotBeEmpty()
        recorded.map { it.provisionerRunResourceId }.toSet() shouldHaveSize 1
        // stored as it arrived, not as the parser understood it
        recorded.map { it.event }.any { it.contains("play_start") } shouldBe true

        api
            .get("/api/v1/deployments/${deployment["id"].asText()}")
            .successful()
            .json()["status"]
            .asText() shouldBe "ok"

        // The point of the whole path: the uploaded distribution is not just on the machine,
        // it is running. The java_service role installed it under the service and started it,
        // so the example answers on its port - and it took a few seconds after the role
        // finished for spring to finish booting.
        val address = provisioned.ipAddressV4.shouldNotBeNull()
        await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
            runCatching { httpGet("http://$address:8080/") }.getOrNull()?.statusCode() == 200
        }
        httpGet("http://$address:8080/").body() shouldContain "visited"

        verifyDeployed(deploymentEntity, provisioned)
    }

    protected fun httpGet(url: String): HttpResponse<String> =
        HttpClient
            .newBuilder()
            .connectTimeout(ofSeconds(5))
            .build()
            .send(
                HttpRequest.newBuilder(URI(url)).timeout(ofSeconds(5)).build(),
                HttpResponse.BodyHandlers.ofString(),
            )

    /**
     * The playbook's own summary line for [server], from what the provisioner logged - the
     * roles leave nothing queryable behind, so what ansible reported is the evidence that they
     * ran. Null until a run finishes.
     */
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

    /**
     * The apply creates a real machine, so it goes even when the test failed before asserting -
     * one left behind bills or keeps its disk until somebody notices, and nothing else will
     * clean it up.
     */
    @AfterEach
    fun destroyCreatedServer() {
        val name = createdServer ?: return
        createdServer = null

        if (machineExists(name)) {
            destroyMachine(name)
        }
    }

    /**
     * Registers through the admin API, the same call `blcks tenant register` makes. Keycloak is
     * mocked, so this exercises everything below it: the user, the tenant, its default resource
     * group and its default environment.
     */
    private fun registerTenant(): RegisteredTenant {
        val subject = keycloakManager.stubRegistration()

        val name = randomName("tenant")
        adminApi()
            .post(
                "/api/v1/admin/register",
                mapOf("name" to name, "email" to "$name@blcks.local", "password" to "password1"),
            ).successful()

        return RegisteredTenant(
            tenantService.getByName(TenantName(name), adminPermissions()).shouldNotBeNull(),
            subject,
        )
    }

    /** A server type request the way `mise dev:seed` creates them. */
    protected fun serverType(
        name: String,
        provider: String,
        cpus: Int,
        memory: Int,
        diskSize: Int,
        diskType: String,
    ): Map<String, Any> =
        mapOf("name" to name, "provider" to provider, "cpus" to cpus, "memory" to memory, "diskSize" to diskSize, "diskType" to diskType)

    protected fun JsonNode.text(field: String): String = get(field).asText()
}
