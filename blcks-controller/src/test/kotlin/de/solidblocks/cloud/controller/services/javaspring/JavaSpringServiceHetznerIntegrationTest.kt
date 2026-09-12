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
 * The second test puts a postgres instance beside the application, the way
 * `JavaSpringServiceLibVirtIntegrationTest` does, on the ground where the two machines share the
 * private network of their environment: the link hands the application the instance's private
 * address, and the application reaches it there. It needs the aws account the instance backs up
 * to (see `BackupRepository`), which `mise dev:controller:test:integration:hetzner` sets too.
 *
 * Tagged `integration`: it bills servers, asks a public certificate authority for a certificate,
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
                // The test profile turns tls off, because nothing local holds a certificate a
                // browser would take. This run is the exception the setting is worth making: its
                // names are real, and what it checks is the certificate a public authority issued
                // for one. Without this the role writes the site block that serves plain http.
                registry.add("solidblocks.ssl-disable") { false }

                // The cadence of the production profile rather than the 5 seconds of the test
                // one: a token answers 3600 requests an hour, and every diff of an environment,
                // a server and a deployment asks the api for each resource it holds. At the test
                // cadence the machines of one run alone spend the hour's worth in minutes, and
                // the dev stack the token also belongs to spends it at the same time. The health
                // checks stay fast, because they open ssh sessions and ask the api for nothing.
                listOf("environments", "servers", "deployments", "services").forEach {
                    registry.add("solidblocks.$it.diff-check-interval") { PROVIDER_DIFF_INTERVAL_SECONDS }
                }
            }

            /**
             * How often a resource group of this run is reconciled. See [ports]: it is the hourly
             * request limit of the token, not the speed of the provider, that sets this.
             */
            private const val PROVIDER_DIFF_INTERVAL_SECONDS = 30

            private const val PROVIDER = "hetzner-cloud-shared"

            /** What caddy answers a plain request to a name it serves over tls with. */
            private const val HTTP_PERMANENT_REDIRECT = 308

            /**
             * How long [verifyServedUnderItsOwnName] waits for the name to answer over https: the
             * record has to reach the certificate authority's resolver, the authority has to
             * answer, and caddy has to have retried after the attempt it made before the record
             * was there.
             */
            private val CERTIFICATE_TIMEOUT = ofMinutes(12)

            /** How often [destroyMachine] offers to remove a volume that is still attached. */
            private const val VOLUME_DELETE_ATTEMPTS = 24

            private val VOLUME_DELETE_INTERVAL = 5.seconds
        }

        private val hetzner by lazy { HetznerApi(HCLOUD_TOKEN!!) }

        private val logStore = LogStoreClient(QUERY_URL)

        /** The smallest hetzner size `mise dev:seed` registers; the name is the hetzner one. */
        override val serverTypeName = "CX23"

        /**
         * Longer than the default: this run reconciles every [PROVIDER_DIFF_INTERVAL_SECONDS]
         * rather than every five seconds, so each phase of a rollout waits out an interval of its
         * own before the next one starts.
         */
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

        /**
         * The apply made the server, the ssh key it was handed and the storage volume it carries,
         * all three named the same.
         *
         * The volume is the reason this is not just a server delete: it outlives the machine by
         * design (see doc/architecture/STORAGE.md), it is made with delete protection on, and a
         * volume nothing removes is one the account keeps paying for. The protection comes off
         * first, because a protected volume refuses the delete.
         */
        override fun destroyMachine(name: String) {
            runBlocking {
                hetzner.servers.get(name)?.let { hetzner.servers.delete(it.id) }
                hetzner.sshKeys.get(name)?.let { hetzner.sshKeys.delete(it.id) }
                hetzner.volumes.get(name)?.let { volume ->
                    hetzner.volumes.changeDeleteProtection(volume.id, false)

                    // the volume of a machine that has just gone is attached for a moment more,
                    // and an attached volume refuses the delete, so this waits it out
                    repeat(VOLUME_DELETE_ATTEMPTS) {
                        if (runCatching { hetzner.volumes.delete(volume.id) }.getOrDefault(false)) return@let
                        delay(VOLUME_DELETE_INTERVAL)
                    }
                }
            }
        }

        /**
         * The name the deployment published. A record is not deleted with the server it points at,
         * so one left behind would point a real name at somebody else's address. Not every
         * deployment published one - a postgres instance has no name - and the api refuses to
         * delete a record it does not hold, so the record is looked up first.
         */
        override fun destroyDeploymentResources(deployment: DeploymentEntity) {
            val recordName = ModelConstants.serviceDomainName(deployment) ?: return
            runBlocking {
                val records = hetzner.dnsRrSets(DNS_ZONE)
                records.get(recordName, RRType.A)?.let { records.delete(recordName, RRType.A) }
            }
        }

        /**
         * A hetzner server has an address on the private network of its environment, given when
         * blcks made the server. That is what the link hands over - not the public address, which
         * is the one this test dials.
         */
        override fun linkedAddress(server: BaseServerEntity) =
            server.shouldBeInstanceOf<EnvironmentServerEntity>().privateIp.shouldNotBeNull()

        /**
         * The setup the example is written for, on the provider with a private network: the base
         * deploys both and reads the address the application got off its report, which
         * [linkedAddress] says is the private one. What is left to check here is that the address
         * is real - the machine at hetzner holds it, on the same network as the application's -
         * because the application answering proves only that it reached some instance.
         */
        @Test
        fun `an application linked to a database reaches it over the private network`() {
            val linked = deployLinkedToDatabase()

            val databaseServer = linked.database.server.shouldBeInstanceOf<EnvironmentServerEntity>()
            val privateIp = databaseServer.privateIp.shouldNotBeNull()
            // two addresses, and the link chose the private one over the public one
            privateIp shouldNotBe databaseServer.ipAddressV4

            // The machine is attached to one network at that very address: the apply gave hetzner
            // the address blcks chose, rather than blcks recording whatever hetzner gave. Read
            // from the provider, not from the entity, which is where the address was chosen.
            val databaseMachine =
                runBlocking { hetzner.servers.get(serverResourceName(databaseServer)) }
                    .shouldNotBeNull()
            databaseMachine.privateNetwork.map { it.ip } shouldBe listOf(privateIp)

            // and the application's machine sits on the same network, which is what makes the
            // address routable from it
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
                // the unit is named after the deployment: environment as well as service
                unit = "${ModelConstants.serviceResourceName(deployment)}.service",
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
            // has to see the record first - so this is a wait, not a single call. Minutes rather
            // than one: an attempt caddy made before the record resolved is backed off, and what
            // is waited for here is its next one.
            val domain = ModelConstants.serviceDomain(deployment, DNS_ZONE).shouldNotBeNull()
            await atMost CERTIFICATE_TIMEOUT withPollInterval ofSeconds(10) until {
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
