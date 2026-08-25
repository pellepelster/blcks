package de.solidblocks.cloud.controller.services.javaspring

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
import de.solidblocks.cloud.model.ansible.AnsibleEventsRepository
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.keycloak.KeycloakManager
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import de.solidblocks.victorialogs.LogsTenant
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.string.shouldContain
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.until
import org.awaitility.kotlin.withPollInterval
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
import java.time.Duration.ofMinutes
import java.time.Duration.ofSeconds

/**
 * The java-spring path on the libvirt provider: the domain is booted and upgraded for real on
 * this machine, so the server type is small on purpose. The local stack's VictoriaLogs is the
 * log store at the end of it, so the shipper the deployment installs is exercised too - the same
 * ground `JavaSpringServiceHetznerIntegrationTest` covers against the dev stack, without leaving
 * this machine. `mise dev:controller:test:integration:libvirt` runs it.
 *
 * Tagged `integration` because it needs qemu, the local stack up (`mise env:local:clean-start`)
 * and the example archive built (`./gradlew dist` in the example).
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
class JavaSpringServiceLibVirtIntegrationTest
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
            /**
             * Claimed before the context starts, so the ansible events url can name it. The socket
             * is closed again right away - a port free now is free a moment later on a machine
             * running one test.
             */
            private val serverPort = ServerSocket(0).use { it.localPort }

            /**
             * Where the machine ships to. `localhost` inside the domain is the domain itself, so
             * the store is named by the address the host answers on for the network the domain is
             * attached to - read from libvirt rather than assumed.
             */
            private val INGEST_URL: String =
                System.getenv("BLCKS_TEST_VICTORIALOGS_INGEST_URL") ?: "http://${libvirtGateway()}:$LOG_STORE_PORT"

            /** Where the test reads: the same instance, from this side of the bridge. */
            private val QUERY_URL: String =
                System.getenv("BLCKS_TEST_VICTORIALOGS_QUERY_URL") ?: "http://localhost:$LOG_STORE_PORT"

            @JvmStatic
            @DynamicPropertySource
            fun ports(registry: DynamicPropertyRegistry) {
                registry.add("server.port") { serverPort }
                registry.add("solidblocks.addresses.ansible-events-url") { ansibleEventsUrl(serverPort) }
                // what the controller hands the machine's shipper. No signing key: the local
                // stack runs no vmauth, so the token is signed with an ephemeral one and read
                // by nobody - see LogsTokenMinter.
                registry.add("victorialogs.url") { INGEST_URL }
            }

            /**
             * The gateway of the libvirt network the domains are attached to, which is this host.
             * Falls back to libvirt's own default for that network, which is what a machine with
             * no answer from `virsh` would have anyway. Everything it reads is a `const` or built
             * here: it runs from [INGEST_URL]'s initializer, before any `val` below is assigned.
             */
            private fun libvirtGateway(): String {
                val xml =
                    runCatching {
                        val process =
                            ProcessBuilder("virsh", "-c", "qemu:///system", "net-dumpxml", NETWORK)
                                .redirectErrorStream(true)
                                .start()
                        val output = process.inputStream.bufferedReader().readText()
                        process.waitFor()
                        output
                    }.getOrDefault("")

                return Regex("<ip address='([^']+)'").find(xml)?.groupValues?.get(1) ?: DEFAULT_GATEWAY
            }

            private const val PROVIDER = "libvirt-local"

            /** The network `LibvirtVm` attaches a domain to unless it is told another one. */
            private const val NETWORK = "default"

            private const val DEFAULT_GATEWAY = "192.168.122.1"

            /** The port `environments/local/docker-compose.core.yml` publishes VictoriaLogs on. */
            private const val LOG_STORE_PORT = 9428
        }

        private val libvirt = LibvirtWrapper()

        private val logStore = LogStoreClient(QUERY_URL)

        override val serverTypeName = "small"

        override fun seedProvider(admin: ApiClient) {
            admin.post("/api/v1/admin/providers/libvirt", mapOf("name" to PROVIDER)).successful()
        }

        /** The libvirt types `mise dev:seed` creates. */
        override fun seedServerTypes(admin: ApiClient) {
            listOf(
                serverType("small", PROVIDER, cpus = 2, memory = 2048, diskSize = 8, diskType = "ssd"),
                serverType("large", PROVIDER, cpus = 4, memory = 4096, diskSize = 16, diskType = "ssd"),
            ).forEach { admin.post("/api/v1/admin/server-types", it).successful() }
        }

        override fun machineExists(name: String) = libvirt.list().contains(name)

        /** A domain left behind keeps its disk image and its name. */
        override fun destroyMachine(name: String) = libvirt.destroy(name)

        /**
         * The vector_service role shipped the application's journal: spring logged its start-up to
         * the unit's journal, the shipper wrote it over the bridge to the local store, and the
         * records carry the ids of everything that runs on the machine.
         *
         * They arrive in the root tenant, where the deployed stack puts them under the service's
         * own - vmauth is what reads a machine's token and files its records under the tenant that
         * token names, and the local stack runs none. So this covers the shipper, its labels and
         * the store; what a token isolates is `JavaSpringServiceHetznerIntegrationTest`'s ground.
         */
        override fun verifyDeployed(
            deployment: DeploymentEntity,
            server: BaseServerEntity,
        ) {
            val serviceResourceId = deployment.service.resourceId

            await atMost ofMinutes(3) withPollInterval ofSeconds(10) until {
                queryLogs(serviceResourceId).isNotEmpty()
            }

            val records = queryLogs(serviceResourceId)
            records.shouldNotBeEmpty()
            records.joinToString("\n").let { body ->
                body shouldContain "\"unit\":\"$serviceResourceId.service\""
                body shouldContain "\"deployment_resource_id\":\"${deployment.resourceId.id}\""
                body shouldContain "\"server_resource_id\":\"${server.resourceId.id}\""
                body shouldContain "\"environment_resource_id\":\"${deployment.environment.resourceId.id}\""
                body shouldContain "\"tenant_resource_id\":\"${deployment.service.resourceGroup.tenant.resourceId.id}\""
            }
        }

        private fun queryLogs(serviceResourceId: ServiceResourceId) =
            logStore.query("service_resource_id:\"$serviceResourceId\"", LogsTenant.ROOT)
    }
