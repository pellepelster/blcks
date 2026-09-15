package de.solidblocks.cloud.controller.services.javaspring

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.testsupport.ApiClient
import de.solidblocks.cloud.controller.testsupport.LibVirtStack
import de.solidblocks.cloud.controller.testsupport.LogStoreClient
import de.solidblocks.cloud.controller.testsupport.MetricsStoreClient
import de.solidblocks.cloud.controller.testsupport.RealSecurityTestConfiguration
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import de.solidblocks.cloud.controller.testsupport.labelValues
import de.solidblocks.cloud.controller.testsupport.verifyHostMetricsShipped
import de.solidblocks.cloud.controller.testsupport.verifyLogsShipped
import de.solidblocks.cloud.controller.testsupport.verifyNoActivityLogErrors
import de.solidblocks.cloud.controller.testsupport.verifyServiceMetricsShipped
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.ansible.AnsibleEventsRepository
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.cloud.model.syft.ServerSyftReportsRepository
import de.solidblocks.core.secret.SecretService
import de.solidblocks.keycloak.KeycloakManager
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.nulls.shouldNotBeNull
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

/**
 * The java-spring path on the libvirt provider: the domain is booted and upgraded for real on this
 * machine, so the server type is small. The local stack's VictoriaLogs is the log store, so the
 * shipper is covered too - the ground `JavaSpringServiceHetznerIntegrationTest` covers against the
 * dev stack. Run with `mise dev:controller:test:integration:libvirt`.
 *
 * Tagged `integration`: it needs qemu, the local stack up (`mise env:local:clean-start`) and the
 * example archive built (`./gradlew dist` in the example).
 */
@ActiveProfiles(TEST_PROFILE)
@SpringBootTest(
    classes = [BackendServiceTestConfiguration::class],
    // fixed but free: the server is told where to post its ansible events before the context
    // exists, so the port cannot be discovered afterwards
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
        secretService: SecretService,
        // what the server reported of the packages it has
        private val serverSyftReportsRepository: ServerSyftReportsRepository,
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
            /** Claimed before the context starts, so the ansible events url can name it. */
            private val serverPort = LibVirtStack.freePort()

            @JvmStatic
            @DynamicPropertySource
            fun ports(registry: DynamicPropertyRegistry) {
                LibVirtStack.properties(registry, serverPort)
            }
        }

        private val libvirt = LibvirtWrapper()

        private val logStore = LogStoreClient(LibVirtStack.storeUrl)

        private val metricsStore = MetricsStoreClient(LibVirtStack.metricsStoreUrl)

        override val serverTypeName = "small"

        override fun seedProvider(admin: ApiClient) {
            admin.post("/api/v1/admin/providers/libvirt", mapOf("name" to LibVirtStack.PROVIDER)).successful()
        }

        override fun seedServerTypes(admin: ApiClient) {
            LibVirtStack.serverTypes().forEach { admin.post("/api/v1/admin/server-types", it).successful() }
        }

        override fun machineExists(name: String) = libvirt.list().contains(name)

        /** A domain left behind keeps its disk image and name. */
        override fun destroyMachine(name: String) = libvirt.destroy(name)

        /**
         * A libvirt domain has no private network of ours: it sits on the network of its host, and
         * the link hands over the address it reported there - the same one this test dials.
         */
        override fun linkedAddress(server: BaseServerEntity) = server.ipAddressV4.shouldNotBeNull()

        /**
         * The setup the example is written for, on this provider: what the base deploys and
         * checks, plus what this provider's stores and the server's own reports say of it.
         */
        @Test
        fun `an application linked to a database keeps its visits in it`() {
            val linked = deployLinkedToDatabase()

            verifyShipped(linked.application.deployment, linked.application.server)

            // and the server reported one SBOM in each format, with its api secret
            verifySbomReported(linked.application.server, serverSyftReportsRepository)

            linked.api.verifyNoActivityLogErrors()

            deleteApplicationLeavingDatabase(linked)

            // and the delete of the application is on the log as cleanly as the rollout was
            linked.api.verifyNoActivityLogErrors()
        }

        /**
         * The readings of the java virtual machine, which [verifyShipped] asserts reached the
         * metric store. Without it the deployment runs no exporter and no `jvm_*` series is ever
         * written.
         */
        override fun serviceConfiguration() = mapOf<String, Any>("metrics" to JavaSpringServiceConfig.JMX_EXPORTER)

        /** Everything this provider's setup can verify once the application answers. */
        override fun verifyDeployed(
            api: ApiClient,
            deployment: DeploymentEntity,
            server: BaseServerEntity,
        ) {
            verifyShipped(deployment, server)
            api.verifyNoActivityLogErrors()
        }

        /** The same log again, with the teardown on it. */
        override fun verifyDeleted(api: ApiClient) {
            api.verifyNoActivityLogErrors()
        }

        /**
         * What this type's deployment shipped, in the two stores: spring logged its start-up to the
         * journal of the unit the java_service role installed, and the shipper sampled the server
         * and read the exporter the service asked for.
         */
        private fun verifyShipped(
            deployment: DeploymentEntity,
            server: BaseServerEntity,
        ) {
            logStore.verifyLogsShipped(
                deployment,
                server,
                // the unit is named after the deployment: environment as well as service
                unit = "${ModelConstants.serviceResourceName(deployment)}.service",
            )

            metricsStore.verifyHostMetricsShipped(deployment, server)

            // the filesystem series are about the storage roots, which say a server is filling up
            metricsStore.labelValues("host_filesystem_free_bytes", server, "mountpoint").shouldContain("/")

            // what the charts of this type are drawn from, read off the application itself. Later
            // than the host's: the exporter has to be up and scraped once.
            metricsStore.verifyServiceMetricsShipped(
                deployment,
                server,
                listOf(
                    "jvm_memory_used_bytes",
                    "jvm_gc_collection_seconds_sum",
                    "jvm_threads_current",
                    "jvm_classes_currently_loaded",
                ),
            )
        }
    }
