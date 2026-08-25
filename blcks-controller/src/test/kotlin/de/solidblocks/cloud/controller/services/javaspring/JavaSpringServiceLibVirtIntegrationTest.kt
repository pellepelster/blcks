package de.solidblocks.cloud.controller.services.javaspring

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.testsupport.ApiClient
import de.solidblocks.cloud.controller.testsupport.RealSecurityTestConfiguration
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import de.solidblocks.cloud.model.ansible.AnsibleEventsRepository
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.keycloak.KeycloakManager
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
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

/**
 * The java-spring path on the libvirt provider: the domain is booted and upgraded for real on
 * this machine, so the server type is small on purpose.
 *
 * Tagged `integration` because it needs qemu and the example archive built (`./gradlew dist` in
 * the example).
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

            @JvmStatic
            @DynamicPropertySource
            fun ports(registry: DynamicPropertyRegistry) {
                registry.add("server.port") { serverPort }
                registry.add("solidblocks.addresses.ansible-events-url") { ansibleEventsUrl(serverPort) }
            }

            private const val PROVIDER = "libvirt-local"
        }

        private val libvirt = LibvirtWrapper()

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
    }
