package de.solidblocks.cloud.controller.services.javaspring

import com.fasterxml.jackson.databind.ObjectMapper
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.testsupport.ApiClient
import de.solidblocks.cloud.controller.testsupport.LogStoreClient
import de.solidblocks.cloud.controller.testsupport.RealSecurityTestConfiguration
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import de.solidblocks.cloud.controller.testsupport.verifyLogsShipped
import de.solidblocks.cloud.controller.testsupport.verifyNoActivityLogErrors
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.ModelConstants.serverResourceName
import de.solidblocks.cloud.model.ansible.AnsibleEventsRepository
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.core.secret.SecretService
import de.solidblocks.hetzner.cloud.HetznerApi
import de.solidblocks.hetzner.cloud.resources.RRType
import de.solidblocks.keycloak.KeycloakManager
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.until
import org.awaitility.kotlin.withPollInterval
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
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
import java.net.ServerSocket
import java.security.cert.X509Certificate
import java.time.Duration
import java.time.Duration.ofMinutes
import java.time.Duration.ofSeconds
import kotlin.time.Duration.Companion.seconds

@ActiveProfiles(TEST_PROFILE)
@SpringBootTest(
    classes = [BackendServiceTestConfiguration::class],
    webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
)
@Import(RealSecurityTestConfiguration::class)
@Tag("integration")
@Tag("hetzner")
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
        secretService: SecretService,
    ) : JavaSpringServiceIntegrationTestBase(
            port,
            tenantService,
            deploymentService,
            serverService,
            entityHealthService,
            ansibleEventsRepository,
            keycloakManager,
            secretService,
        ) {
        companion object {
            private val serverPort = ServerSocket(0).use { it.localPort }

            private val HCLOUD_TOKEN: String? = System.getenv("HCLOUD_TOKEN")

            private val INGEST_URL: String? = System.getenv("BLCKS_TEST_VICTORIALOGS_INGEST_URL")

            private val SIGNING_KEY: String? = System.getenv("BLCKS_TEST_VICTORIALOGS_SIGNING_KEY")

            private val QUERY_URL: String = System.getenv("BLCKS_TEST_VICTORIALOGS_QUERY_URL") ?: "http://localhost:9429"

            private val DNS_ZONE: String = System.getenv("BLCKS_TEST_DNS_ZONE") ?: "blcks-test.de"

            @JvmStatic
            @DynamicPropertySource
            fun ports(registry: DynamicPropertyRegistry) {
                registry.add("server.port") { serverPort }
                registry.add("solidblocks.addresses.base-address") { baseAddress(serverPort) }
                registry.add("victorialogs.url") { INGEST_URL ?: "http://localhost:9428" }
                registry.add("victorialogs.signing-key") { SIGNING_KEY ?: "" }
                registry.add("solidblocks.root-domain") { DNS_ZONE }
                registry.add("solidblocks.ssl-disable") { false }

                listOf("environments", "servers", "deployments", "services").forEach {
                    registry.add("solidblocks.$it.diff-check-interval") { PROVIDER_DIFF_INTERVAL_SECONDS }
                }
            }

            private const val PROVIDER_DIFF_INTERVAL_SECONDS = 30

            private const val PROVIDER = "hetzner-cloud-shared"

            private const val HTTP_PERMANENT_REDIRECT = 308

            private val CERTIFICATE_TIMEOUT = ofMinutes(12)

            private const val VOLUME_DELETE_ATTEMPTS = 24

            private val VOLUME_DELETE_INTERVAL = 5.seconds
        }

        private val hetzner by lazy { HetznerApi(HCLOUD_TOKEN!!) }

        private val logStore = LogStoreClient(QUERY_URL)

        override val serverTypeName = "CX23"

        override val rolloutTimeout: Duration = ofMinutes(25)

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

        override fun destroyMachine(name: String) {
            runBlocking {
                hetzner.servers.get(name)?.let { hetzner.servers.delete(it.id) }
                hetzner.sshKeys.get(name)?.let { hetzner.sshKeys.delete(it.id) }
                hetzner.volumes.get(name)?.let { volume ->
                    hetzner.volumes.changeDeleteProtection(volume.id, false)

                    repeat(VOLUME_DELETE_ATTEMPTS) {
                        if (runCatching { hetzner.volumes.delete(volume.id) }.getOrDefault(false)) return@let
                        delay(VOLUME_DELETE_INTERVAL)
                    }
                }
            }
        }

        override fun destroyDeploymentResources(deployment: DeploymentEntity) {
            val recordName = ModelConstants.serviceDomainName(deployment) ?: return
            runBlocking {
                val records = hetzner.dnsRrSets(DNS_ZONE)
                records.get(recordName, RRType.A)?.let { records.delete(recordName, RRType.A) }
            }
        }

        override fun linkedAddress(server: BaseServerEntity) =
            server.shouldBeInstanceOf<EnvironmentServerEntity>().privateIp.shouldNotBeNull()

        @Test
        fun `an application linked to a database reaches it over the private network`() {
            val linked = deployLinkedToDatabase()

            val databaseServer = linked.database.server.shouldBeInstanceOf<EnvironmentServerEntity>()
            val privateIp = databaseServer.privateIp.shouldNotBeNull()
            privateIp shouldNotBe databaseServer.ipAddressV4

            val databaseMachine =
                runBlocking { hetzner.servers.get(serverResourceName(databaseServer)) }
                    .shouldNotBeNull()
            databaseMachine.privateNetwork.map { it.ip } shouldBe listOf(privateIp)

            val applicationServer = linked.application.server.shouldBeInstanceOf<EnvironmentServerEntity>()
            val applicationMachine =
                runBlocking { hetzner.servers.get(serverResourceName(applicationServer)) }
                    .shouldNotBeNull()
            applicationMachine.privateNetwork.map { it.network } shouldBe databaseMachine.privateNetwork.map { it.network }
            applicationMachine.privateNetwork.map { it.ip } shouldBe listOf(applicationServer.privateIp.shouldNotBeNull())

            logStore.verifyLogsShipped(
                linked.application.deployment,
                linked.application.server,
                unit = "${ModelConstants.serviceResourceName(linked.application.deployment)}.service",
            )
            linked.api.verifyNoActivityLogErrors()

            deleteApplicationLeavingDatabase(linked)
        }

        override fun verifyDeployed(
            api: ApiClient,
            deployment: DeploymentEntity,
            server: BaseServerEntity,
        ) {
            verifyServedUnderItsOwnName(deployment, server)

            logStore.verifyLogsShipped(
                deployment,
                server,
                unit = "${ModelConstants.serviceResourceName(deployment)}.service",
            )
            api.verifyNoActivityLogErrors()
        }

        private fun verifyServedUnderItsOwnName(
            deployment: DeploymentEntity,
            server: BaseServerEntity,
        ) {
            val recordName = ModelConstants.serviceDomainName(deployment).shouldNotBeNull()
            val record = runBlocking { hetzner.dnsRrSets(DNS_ZONE).get(recordName, RRType.A) }.shouldNotBeNull()
            record.rrset.records.map { it.value } shouldBe listOf(server.ipAddressV4)

            val domain = ModelConstants.serviceDomain(deployment, DNS_ZONE).shouldNotBeNull()
            await atMost CERTIFICATE_TIMEOUT withPollInterval ofSeconds(10) until {
                runCatching { httpGet("https://$domain/") }.getOrNull()?.statusCode() == 200
            }

            val response = httpGet("https://$domain/", accept = "application/json")
            response.statusCode() shouldBe 200

            val certificate =
                response
                    .sslSession()
                    .get()
                    .peerCertificates
                    .first() as X509Certificate
            certificate.subjectAlternativeNames.map { it[1] } shouldContainExactly listOf(domain)

            ObjectMapper().readTree(response.body())["visited"].asLong() shouldBeGreaterThan 0

            val plain = httpGet("http://$domain/")
            plain.statusCode() shouldBe HTTP_PERMANENT_REDIRECT
            plain.headers().firstValue("location").get() shouldBe "https://$domain/"
        }
    }
