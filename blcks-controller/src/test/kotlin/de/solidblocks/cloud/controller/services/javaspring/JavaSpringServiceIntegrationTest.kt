package de.solidblocks.cloud.controller.services.javaspring

import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.testsupport.ApiClient
import de.solidblocks.cloud.controller.testsupport.IntegrationAuth
import de.solidblocks.cloud.controller.testsupport.RealSecurityTestConfiguration
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import de.solidblocks.cloud.controller.testsupport.stubRegistration
import de.solidblocks.cloud.model.ModelConstants.serverName
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.hetzner.cloud.HetznerApi
import de.solidblocks.keycloak.KeycloakManager
import de.solidblocks.provisioner.ansible.AnsibleRolesProvisioner
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldEndWith
import io.kotest.matchers.string.shouldStartWith
import kotlinx.coroutines.runBlocking
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.until
import org.awaitility.kotlin.withPollInterval
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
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
 * and deploy it.
 *
 * Every call goes through the real security chain - the admin calls with the admin token, the
 * tenant calls with a signed bearer token whose keys come from a local jwk set (see
 * [IntegrationAuth]). No keycloak is involved, and nothing about token validation is relaxed.
 *
 * Tagged `integration` because it needs that archive built (`./gradlew dist` in the example).
 */
@ActiveProfiles(TEST_PROFILE)
@SpringBootTest(
    classes = [BackendServiceTestConfiguration::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
)
@Import(RealSecurityTestConfiguration::class)
// @Tag("integration")
@ExtendWith(ModelTestbedExtension::class)
class JavaSpringServiceIntegrationTest
    @Autowired
    constructor(
        @param:LocalServerPort private val port: Int,
        private val tenantService: TenantService,
        private val deploymentService: DeploymentService,
        // the stand-in from BackendServiceTestConfiguration; registering only has to get a
        // subject and a group id back, which is all of keycloak this path touches
        private val keycloakManager: KeycloakManager,
    ) {
        companion object {
            @JvmStatic
            @DynamicPropertySource
            fun jwkSetUri(registry: DynamicPropertyRegistry) {
                // the only thing standing in for keycloak: where the decoder fetches its keys
                registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri") { IntegrationAuth.jwkSetUri() }
                registry.add("solidblocks.admin.token") { IntegrationAuth.ADMIN_TOKEN }
            }

            /** The same token the local stack seeds; the apply really calls hetzner with it. */
            private fun hcloudToken(): String =
                checkNotNull(System.getenv("HCLOUD_TOKEN")?.takeIf { it.isNotBlank() }) {
                    "HCLOUD_TOKEN is not set; this test provisions a real server"
                }

            private const val PROVIDER = "hetzner-cloud-shared"

            private const val SERVER_TYPE = "CX23"

            /** Issuer and audience the real decoder enforces, from the same properties it reads. */
            private const val ISSUER = "http://localhost:8081/realms/blcks"

            private const val CLIENT_ID = "blcks-frontend"

            /**
             * Built by the example's own gradle build, so it is a real distribution rather than a
             * hand-assembled zip - which is the point of uploading it here.
             */
            private fun exampleDistZip(): Path {
                val zip =
                    Path
                        .of(System.getProperty("user.dir"))
                        .parent
                        .resolve("contrib/examples/java-spring/build/distributions/dist.zip")

                check(Files.exists(zip)) {
                    "$zip does not exist, build it with './gradlew dist' in contrib/examples/java-spring"
                }

                return zip
            }
        }

        /** Set as soon as the name is known, so cleanup runs even if the wait times out. */
        private var createdServer: String? = null

        /** Every line the ansible provisioner logged, the playbook's own output included. */
        private val ansibleLog = ListAppender<ILoggingEvent>()

        private val hetzner = HetznerApi(hcloudToken())

        private fun baseUrl() = "http://localhost:$port"

        private fun adminApi() = ApiClient(baseUrl(), "Admin ${IntegrationAuth.ADMIN_TOKEN}")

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

            seedProviderAndServerTypes()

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
            val deployment =
                api
                    .post(
                        "/api/v1/deployments",
                        mapOf(
                            "service" to serviceId,
                            "environment" to environment["id"].asText(),
                            "version" to null,
                            "serverType" to SERVER_TYPE,
                        ),
                    ).successful()
                    .json()

            deployment["service"]["id"].asText() shouldBe serviceId
            deployment["environment"]["id"].asText() shouldBe environment["id"].asText()

            // the deployment owns its server, named after the pair it belongs to
            val server = deployment["server"].shouldNotBeNull()
            val serverName = server["name"].asText()
            serverName shouldStartWith
                "${tenant.name.name}-${environment["name"].asText()}-${service["name"].asText()}-"
            serverName shouldEndWith server["resourceId"].asText()

            // What the machine is called at hetzner, from the one function that decides that -
            // the api reports the display name, which is a different string. Registered for
            // cleanup as soon as it is known, before the wait: the apply runs on its own
            // schedule, so a failure below can still leave a server behind.
            val hetznerName =
                deploymentService
                    .get(DeploymentId(UUID.fromString(deployment["id"].asText())), adminPermissions())
                    .shouldNotBeNull()
                    .let { serverName(it) }
                    .shouldNotBeNull()
            createdServer = hetznerName

            // From here the jobs take over: the deployment's diff finds the server missing at
            // hetzner, schedules the apply, and the apply creates it.

            await atMost ofMinutes(3) withPollInterval ofSeconds(5) until {
                runBlocking { hetzner.servers.get(hetznerName) } != null
            }

            val created = runBlocking { hetzner.servers.get(hetznerName) }.shouldNotBeNull()
            created.type.name shouldBe SERVER_TYPE.lowercase()

            // The machine existing is not the role having been applied: the common role still runs
            // over ssh afterwards, and it upgrades the whole system. Asserted on ansible's own
            // recap rather than on the deployment status - a failed role application still leaves
            // the deployment reporting ok, because the roles always diff as up-to-date and the
            // next diff overwrites the failed apply's error.
            await atMost ofMinutes(12) withPollInterval ofSeconds(10) until {
                ansibleRecap(hetznerName) != null
            }

            val recap = ansibleRecap(hetznerName).shouldNotBeNull()
            recap shouldContain "unreachable=0"
            recap shouldContain "failed=0"

            api
                .get("/api/v1/deployments/${deployment["id"].asText()}")
                .successful()
                .json()["status"]
                .asText() shouldBe "ok"
        }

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

        /**
         * The apply creates a real server and the ssh key it was handed, both named the same, so
         * both go even when the test failed before asserting - a leaked server bills until
         * somebody notices, and a leaked key just piles up.
         */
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
        fun destroyCreatedServer() {
            val name = createdServer ?: return
            createdServer = null

            runBlocking {
                hetzner.servers.get(name)?.let { hetzner.servers.delete(it.id) }
                hetzner.sshKeys.get(name)?.let { hetzner.sshKeys.delete(it.id) }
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

        /** The provider and server types `mise dev:seed` creates, minus the real hcloud token. */
        private fun seedProviderAndServerTypes() {
            val admin = adminApi()

            admin
                .post(
                    "/api/v1/admin/providers/hetzner-cloud",
                    mapOf("name" to PROVIDER, "apiKey" to hcloudToken()),
                ).successful()

            listOf(
                mapOf("name" to SERVER_TYPE, "provider" to PROVIDER, "cpus" to 2, "memory" to 4096, "diskSize" to 40, "diskType" to "nvme"),
                mapOf("name" to "CX33", "provider" to PROVIDER, "cpus" to 4, "memory" to 8192, "diskSize" to 80, "diskType" to "nvme"),
            ).forEach { admin.post("/api/v1/admin/server-types", it).successful() }
        }
    }
