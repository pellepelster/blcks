package de.solidblocks.cloud.controller.services.javaspring

import com.fasterxml.jackson.databind.ObjectMapper
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.testsupport.ApiClient
import de.solidblocks.cloud.controller.testsupport.LogStoreClient
import de.solidblocks.cloud.controller.testsupport.RealSecurityTestConfiguration
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.ansible.AnsibleEventsRepository
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.hetzner.cloud.HetznerApi
import de.solidblocks.hetzner.cloud.resources.RRType
import de.solidblocks.keycloak.KeycloakManager
import de.solidblocks.victorialogs.LogsTenant
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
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
import java.security.cert.X509Certificate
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
 * The same token holds the dns of [DNS_ZONE], which is the root domain of this run: the rollout
 * publishes the service's own name in that zone, and the test dials the application under that
 * name over https - so what it checks is the whole chain, from the record at hetzner through the
 * certificate caddy was issued to the application behind it.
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
             * The zone the rollout publishes its names in, and the root domain of this run.
             * `HCLOUD_TOKEN` has to hold it: the dns of a zone comes from the same api the
             * machines do.
             */
            private val DNS_ZONE: String = System.getenv("BLCKS_TEST_DNS_ZONE") ?: "blcks-test.de"

            @JvmStatic
            @DynamicPropertySource
            fun ports(registry: DynamicPropertyRegistry) {
                registry.add("server.port") { serverPort }
                registry.add("solidblocks.addresses.ansible-events-url") { ansibleEventsUrl(serverPort) }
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
         * The name the rollout published. It outlives the machine - a record is not deleted with
         * the server it points at - so a run that left one behind would point a name in a real
         * zone at an address that is handed to somebody else.
         */
        override fun destroyDeploymentResources(deployment: DeploymentEntity) {
            val recordName = ModelConstants.serviceDomainName(deployment) ?: return
            runBlocking { hetzner.dnsRrSets(DNS_ZONE).delete(recordName, RRType.A) }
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
            verifyServedUnderItsOwnName(deployment, server)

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

        /**
         * The service answers on the name it was given, over https, with a certificate a public
         * certificate authority issued for exactly that name.
         *
         * Everything this checks had to happen in order: the deployment's group published an A
         * record in the zone holding the machine's address, its roles waited for that record,
         * caddy asked Let's Encrypt for a certificate and was answered on the name, and it
         * forwards to the application on the port the service declared. The body is the example's
         * own, so the answer came from the application and not from caddy.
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

        /** The records of the service in [tenant]; the loopback port skips vmauth, so the tenant is named here. */
        private fun queryLogs(
            serviceResourceId: ServiceResourceId,
            tenant: LogsTenant,
        ) = logStore.query("service_resource_id:\"$serviceResourceId\"", tenant)
    }
