package de.solidblocks.cloud.controller.services.javaspring

import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.testsupport.ApiClient
import de.solidblocks.cloud.controller.testsupport.RealSecurityTestConfiguration
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import de.solidblocks.cloud.model.ansible.AnsibleEventsRepository
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.hetzner.cloud.HetznerApi
import de.solidblocks.keycloak.KeycloakManager
import de.solidblocks.victorialogs.LogsTenant
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.string.shouldContain
import kotlinx.coroutines.runBlocking
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.until
import org.awaitility.kotlin.withPollInterval
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.net.ServerSocket
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration.ofMinutes
import java.time.Duration.ofSeconds

/**
 * The java-spring path on the hetzner cloud provider, with a real server in the project
 * `HCLOUD_TOKEN` opens, and a real log store at the end of it: the machine's shipper writes to
 * the VictoriaLogs at [INGEST_URL] with the ingest account, and the test reads the application's
 * journal back through [QUERY_URL] - the loopback port of the same instance, tunnelled here with
 * `mise env:dev:logs:ui`. `mise dev:controller:test:integration:hetzner` sets all of it from the
 * dev stack's terraform outputs.
 *
 * Tagged `integration`: it bills a server, and it skips rather than fails without the variables.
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
class JavaSpringServiceHetznerIntegrationTest
    @Autowired
    constructor(
        @param:LocalServerPort port: Int,
        tenantService: TenantService,
        deploymentService: DeploymentService,
        serverService: ServerService,
        entityHealthService: EntityHealthService,
        ansibleEventsRepository: AnsibleEventsRepository,
        keycloakManager: KeycloakManager,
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
            private val serverPort = ServerSocket(0).use { it.localPort }

            private val HCLOUD_TOKEN: String? = System.getenv("HCLOUD_TOKEN")

            /** Where the machine ships to: the log store's vmauth, reachable from the machine. */
            private val INGEST_URL: String? = System.getenv("BLCKS_TEST_VICTORIALOGS_INGEST_URL")

            /** What the controller signs the machine's write token with; vmauth holds its public half. */
            private val SIGNING_KEY: String? = System.getenv("BLCKS_TEST_VICTORIALOGS_SIGNING_KEY")

            /** Where the test reads: the same store's unauthenticated loopback port, tunnelled here. */
            private val QUERY_URL: String = System.getenv("BLCKS_TEST_VICTORIALOGS_QUERY_URL") ?: "http://localhost:9429"

            @JvmStatic
            @DynamicPropertySource
            fun ports(registry: DynamicPropertyRegistry) {
                registry.add("server.port") { serverPort }
                registry.add("solidblocks.addresses.ansible-events-url") { ansibleEventsUrl(serverPort) }
                // what the controller hands the machine's shipper; the fallbacks only keep the
                // context bootable when the test is going to be skipped anyway
                registry.add("victorialogs.url") { INGEST_URL ?: "http://localhost:9428" }
                registry.add("victorialogs.signing-key") { SIGNING_KEY ?: "" }
            }

            private const val PROVIDER = "hetzner-cloud-shared"
        }

        private val hetzner by lazy { HetznerApi(HCLOUD_TOKEN!!) }

        /** The smallest hetzner size `mise dev:seed` registers; the name is the hetzner one. */
        override val serverTypeName = "CX23"

        @BeforeEach
        fun requireCredentials() {
            assumeTrue(!HCLOUD_TOKEN.isNullOrBlank(), "HCLOUD_TOKEN is not set")
            assumeTrue(!INGEST_URL.isNullOrBlank(), "BLCKS_TEST_VICTORIALOGS_INGEST_URL is not set")
            assumeTrue(!SIGNING_KEY.isNullOrBlank(), "BLCKS_TEST_VICTORIALOGS_SIGNING_KEY is not set")
        }

        override fun seedProvider(admin: ApiClient) {
            admin
                .post("/api/v1/admin/providers/hetzner-cloud", mapOf("name" to PROVIDER, "apiKey" to HCLOUD_TOKEN!!))
                .successful()
        }

        override fun seedServerTypes(admin: ApiClient) {
            listOf(
                serverType("CX23", PROVIDER, cpus = 2, memory = 4096, diskSize = 40, diskType = "nvme"),
                serverType("CX33", PROVIDER, cpus = 4, memory = 8192, diskSize = 80, diskType = "nvme"),
            ).forEach { admin.post("/api/v1/admin/server-types", it).successful() }
        }

        override fun machineExists(name: String) = runBlocking { hetzner.servers.get(name) != null }

        /** The apply created the server and the ssh key it was handed, both named the same. */
        override fun destroyMachine(name: String) {
            runBlocking {
                hetzner.servers.get(name)?.let { hetzner.servers.delete(it.id) }
                hetzner.sshKeys.get(name)?.let { hetzner.sshKeys.delete(it.id) }
            }
        }

        /**
         * The vector_service role shipped the application's journal: spring logged its start-up to
         * the unit's journal, the shipper wrote it with the token the controller minted for this
         * machine, and the store filed it under the tenant that token names - not the root tenant
         * the platform's own writers use, and not under any tenant the machine could have asked
         * for, which is what the token is for.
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

            // the machine's records are in its own tenant and nowhere else: root holds the
            // platform's own writers, and the store never answers across tenants
            queryLogs(serviceResourceId, LogsTenant.ROOT).shouldBeEmpty()

            val records = queryLogs(serviceResourceId, tenant)
            records.shouldNotBeEmpty()
            records.joinToString("\n").let { body ->
                body shouldContain "\"unit\":\"$serviceResourceId.service\""
                body shouldContain "\"deployment_resource_id\":\"${deployment.resourceId.id}\""
                body shouldContain "\"server_resource_id\":\"${server.resourceId.id}\""
                body shouldContain "\"environment_resource_id\":\"${deployment.environment.resourceId.id}\""
                body shouldContain "\"tenant_resource_id\":\"${deployment.service.resourceGroup.tenant.resourceId.id}\""
            }
        }

        /** The records of the service in [tenant], one json document per line, as LogsQL answers. */
        private fun queryLogs(
            serviceResourceId: ServiceResourceId,
            tenant: LogsTenant,
        ): List<String> {
            val query = URLEncoder.encode("service_resource_id:\"$serviceResourceId\"", Charsets.UTF_8)
            val response =
                HttpClient
                    .newBuilder()
                    .connectTimeout(ofSeconds(5))
                    .build()
                    .send(
                        HttpRequest
                            .newBuilder(URI("$QUERY_URL/select/logsql/query"))
                            .timeout(ofSeconds(10))
                            .header("Content-Type", "application/x-www-form-urlencoded")
                            // the loopback port skips vmauth, so the tenant is named here
                            .header(LogsTenant.ACCOUNT_ID_HEADER, tenant.accountId.toString())
                            .header(LogsTenant.PROJECT_ID_HEADER, tenant.projectId.toString())
                            .POST(HttpRequest.BodyPublishers.ofString("query=$query&limit=50"))
                            .build(),
                        HttpResponse.BodyHandlers.ofString(),
                    )
            check(response.statusCode() == 200) { "query failed with ${response.statusCode()}: ${response.body()}" }
            return response.body().lines().filter { it.isNotBlank() }
        }
    }
