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
import de.solidblocks.cloud.model.ansible.AnsibleEventsRepository
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.hetzner.cloud.HetznerApi
import de.solidblocks.hetzner.cloud.resources.RRType
import de.solidblocks.keycloak.KeycloakManager
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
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
import java.security.cert.X509Certificate
import java.time.Duration.ofMinutes
import java.time.Duration.ofSeconds

/**
 * The java-spring path on the hetzner cloud provider, with a real server in the project
 * `HCLOUD_TOKEN` opens and a real log store: the shipper writes to the VictoriaLogs at
 * [INGEST_URL], and the test reads the journal back through [QUERY_URL], the loopback port of the
 * same instance tunnelled with `mise env:dev:logs:ui`.
 * `mise dev:controller:test:integration:hetzner` sets all of it from the dev stack.
 *
 * The same token holds the dns of [DNS_ZONE], the root domain of this run. The deployment
 * publishes the service's name there and the test dials it over https, so the whole chain is
 * checked: the record at hetzner, the certificate caddy was issued, and the application.
 *
 * Tagged `integration`: it bills a server, asks a public certificate authority for a certificate,
 * and skips rather than fails without the variables.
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

            /**
             * The zone the deployment publishes its names in, and the root domain of this run.
             * `HCLOUD_TOKEN` has to hold it, because dns and machines come from one api.
             */
            private val DNS_ZONE: String = System.getenv("BLCKS_TEST_DNS_ZONE") ?: "blcks-test.de"

            @JvmStatic
            @DynamicPropertySource
            fun ports(registry: DynamicPropertyRegistry) {
                registry.add("server.port") { serverPort }
                // pinned, and not left to follow the root domain below: that is the real dev
                // environment, and a machine of this run would report to its live api
                registry.add("solidblocks.addresses.base-address") { baseAddress(serverPort) }
                // what the controller hands the machine's shipper; the fallbacks only keep the
                // context bootable when the test is going to be skipped anyway
                registry.add("victorialogs.url") { INGEST_URL ?: "http://localhost:9428" }
                registry.add("victorialogs.signing-key") { SIGNING_KEY ?: "" }
                // the zone every name of this run is published under, which is what makes the
                // record resolvable and the certificate issuable
                registry.add("solidblocks.root-domain") { DNS_ZONE }
            }

            private const val PROVIDER = "hetzner-cloud-shared"

            /** What caddy answers a plain request to a name it serves over tls with. */
            private const val HTTP_PERMANENT_REDIRECT = 308
        }

        private val hetzner by lazy { HetznerApi(HCLOUD_TOKEN!!) }

        private val logStore = LogStoreClient(QUERY_URL)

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
         * The name the deployment published. A record is not deleted with the server it points at,
         * so one left behind would point a real name at somebody else's address.
         */
        override fun destroyDeploymentResources(deployment: DeploymentEntity) {
            val recordName = ModelConstants.serviceDomainName(deployment) ?: return
            runBlocking { hetzner.dnsRrSets(DNS_ZONE).delete(recordName, RRType.A) }
        }

        /**
         * The vector_service role shipped the application's journal: spring logged its start-up,
         * the shipper wrote it with the token the controller minted for this server, and the store
         * filed it under the tenant that token names rather than one the server asked for.
         */
        override fun verifyDeployed(
            api: ApiClient,
            deployment: DeploymentEntity,
            server: BaseServerEntity,
        ) {
            verifyServedUnderItsOwnName(deployment, server)

            logStore.verifyLogsShipped(
                deployment,
                server,
                unit = "${deployment.service.resourceId}.service",
            )
            api.verifyNoActivityLogErrors()
        }

        /**
         * The service answers on its own name, over https, with a certificate a public certificate
         * authority issued for that name.
         *
         * All of it had to happen in order: the deployment published an A record with the server's
         * address, its roles waited for it, caddy was issued a certificate on the name, and it
         * forwards to the declared port. The body is the example's, so the application answered.
         */
        private fun verifyServedUnderItsOwnName(
            deployment: DeploymentEntity,
            server: BaseServerEntity,
        ) {
            // the record is named relative to the zone, and holds the address of the machine the
            // rollout landed on - not an address the group was told, one it resolved
            val recordName = ModelConstants.serviceDomainName(deployment).shouldNotBeNull()
            val record = runBlocking { hetzner.dnsRrSets(DNS_ZONE).get(recordName, RRType.A) }.shouldNotBeNull()
            record.rrset.records.map { it.value } shouldBe listOf(server.ipAddressV4)

            // Issuing a certificate takes a round trip to a public certificate authority, which
            // has to see the record first - so this is a wait, not a single call.
            val domain = ModelConstants.serviceDomain(deployment, DNS_ZONE).shouldNotBeNull()
            await atMost ofMinutes(5) withPollInterval ofSeconds(10) until {
                runCatching { httpGet("https://$domain/") }.getOrNull()?.statusCode() == 200
            }

            val response = httpGet("https://$domain/", accept = "application/json")
            response.statusCode() shouldBe 200

            // Trusted by the jvm's own store, which is what makes this a real certificate rather
            // than the one caddy would have made for itself, and issued for this name alone.
            val certificate =
                response
                    .sslSession()
                    .get()
                    .peerCertificates
                    .first() as X509Certificate
            certificate.subjectAlternativeNames.map { it[1] } shouldContainExactly listOf(domain)

            // and what answers behind it is the application, not the web server
            ObjectMapper().readTree(response.body())["visited"].asLong() shouldBeGreaterThan 0

            // a name served over tls does not stay reachable without it: caddy sends the plain
            // request to the same name over https instead of answering it
            val plain = httpGet("http://$domain/")
            plain.statusCode() shouldBe HTTP_PERMANENT_REDIRECT
            plain.headers().firstValue("location").get() shouldBe "https://$domain/"
        }
    }
