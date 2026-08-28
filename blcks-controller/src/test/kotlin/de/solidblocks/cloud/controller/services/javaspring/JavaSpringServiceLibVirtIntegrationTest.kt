package de.solidblocks.cloud.controller.services.javaspring

import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.testsupport.ApiClient
import de.solidblocks.cloud.controller.testsupport.LibVirtStack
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
import io.kotest.matchers.collections.shouldBeEmpty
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
            /** Claimed before the context starts, so the ansible events url can name it. */
            private val serverPort = LibVirtStack.freePort()

            @JvmStatic
            @DynamicPropertySource
            fun ports(registry: DynamicPropertyRegistry) {
                LibVirtStack.properties(registry, serverPort, ansibleEventsUrl(serverPort))
            }
        }

        private val libvirt = LibvirtWrapper()

        private val logStore = LogStoreClient(LibVirtStack.storeUrl)

        override val serverTypeName = "small"

        override fun seedProvider(admin: ApiClient) {
            admin.post("/api/v1/admin/providers/libvirt", mapOf("name" to LibVirtStack.PROVIDER)).successful()
        }

        override fun seedServerTypes(admin: ApiClient) {
            LibVirtStack.serverTypes().forEach { admin.post("/api/v1/admin/server-types", it).successful() }
        }

        override fun machineExists(name: String) = libvirt.list().contains(name)

        /** A domain left behind keeps its disk image and its name. */
        override fun destroyMachine(name: String) = libvirt.destroy(name)

        /**
         * The vector_service role shipped the application's journal: spring logged its start-up to
         * the unit's journal, the shipper wrote it over the bridge with the token the controller
         * minted for this machine, and the local stack's vmauth filed it under the tenant that
         * token names - not the root tenant, and not one the machine could have asked for. The
         * records carry the ids of everything that runs on the machine.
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

            // the deployment log view reads this tenant and no other, so a record in root is a
            // record the view never shows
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

        /** The records of the service in [tenant]; the store's own port skips vmauth, so it is named here. */
        private fun queryLogs(
            serviceResourceId: ServiceResourceId,
            tenant: LogsTenant,
        ) = logStore.query("service_resource_id:\"$serviceResourceId\"", tenant)
    }
