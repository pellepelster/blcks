package de.solidblocks.cloud.controller.services.javaspring

import com.fasterxml.jackson.databind.ObjectMapper
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.testsupport.ApiClient
import de.solidblocks.cloud.controller.testsupport.LibVirtStack
import de.solidblocks.cloud.controller.testsupport.RealSecurityTestConfiguration
import de.solidblocks.cloud.controller.testsupport.ServiceDeploymentIntegrationTestBase
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import de.solidblocks.cloud.controller.testsupport.verifyNoActivityLogErrors
import de.solidblocks.cloud.model.ansible.AnsibleEventsRepository
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.infra.test.cli.BlcksCli
import de.solidblocks.infra.test.cli.BlcksCliSession
import de.solidblocks.infra.test.examples.JavaSpringExample
import de.solidblocks.keycloak.KeycloakManager
import de.solidblocks.provisioner.libvirt.LibvirtWrapper
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.until
import org.awaitility.kotlin.withPollInterval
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
import java.nio.file.Files
import java.time.Duration.ofMinutes
import java.time.Duration.ofSeconds

/**
 * The java-spring path as a person walks it from a terminal: the archive is uploaded and the
 * service rolled out with `blcks`, on the libvirt provider, so the domain is booted for real on
 * this machine.
 *
 * [JavaSpringServiceLibVirtIntegrationTest] walks the same path over http and verifies what the
 * machine ships afterwards. This one verifies the CLI: that `java-spring upload-artifact` stores
 * the archive and selects it, and that `services deploy` makes the rollout the console makes.
 * Everything after the rollout is asked for is the same, so the wait and its assertions are
 * [awaitDeployed]'s.
 *
 * The api answers on [BlcksCli.LOCAL_PORT] rather than on a free port, because the CLI reaches a
 * closed set of installations and `BLCKS_ENV=local` is the one on this machine. A controller of
 * the developer's own on that port therefore stops this test from starting.
 *
 * Tagged `integration`: it needs qemu, the local stack up (`mise env:local:clean-start`), the api
 * client generated (`mise run dev:generate`) and the example archive built.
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
class JavaSpringServiceCliLibVirtIntegrationTest
    @Autowired
    constructor(
        @param:LocalServerPort port: Int,
        tenantService: TenantService,
        deploymentService: DeploymentService,
        serverService: ServerService,
        entityHealthService: EntityHealthService,
        ansibleEventsRepository: AnsibleEventsRepository,
        keycloakManager: KeycloakManager,
    ) : ServiceDeploymentIntegrationTestBase(
            port,
            tenantService,
            deploymentService,
            serverService,
            entityHealthService,
            ansibleEventsRepository,
            keycloakManager,
        ) {
        companion object {
            /** The port the CLI reaches this installation on; see the class comment. */
            @JvmStatic
            @DynamicPropertySource
            fun ports(registry: DynamicPropertyRegistry) {
                LibVirtStack.properties(registry, BlcksCli.LOCAL_PORT)
            }

            /** The name the example's archive is uploaded under, which its gradle build decides. */
            private const val ARCHIVE = "java-spring-wuphf.zip"

            /** The port the example listens on inside its machine; not this controller's. */
            private const val APPLICATION_PORT = 8080
        }

        private val libvirt = LibvirtWrapper()

        private val mapper = ObjectMapper()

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

        @Test
        fun `an archive is uploaded and the service deployed from the command line`() {
            val registered = registerTenant()
            val api = tenantApi(registered)

            // signed in as the CLI's own keycloak client, which is what a device flow hands it
            val cli = BlcksCliSession({ tenantToken(registered, CLI_CLIENT_ID) })

            seedProvider(adminApi())
            seedServerTypes(adminApi())

            // The service is made over http: creating one is the console's job and the CLI has no
            // command for it. Everything the CLI does have a command for, it does below.
            val name = randomName("app")
            val service = api.post("/api/v1/services/java-spring", mapOf("name" to name)).successful().json()

            // the stored session reaches the api at all, and as the tenant that registered
            cli.run("auth", "whoami").successful().stdout shouldContain registered.tenant.name.name

            val zip = JavaSpringExample.ensureBuilt().distZip
            val uploaded =
                mapper.readTree(
                    cli
                        .json("java-spring", "upload-artifact", zip.toString(), "--name", name)
                        .successful()
                        .stdout,
                )
            uploaded["filename"].asText() shouldBe ARCHIVE
            uploaded["generation"].asInt() shouldBe 1
            uploaded["sizeBytes"].asLong() shouldBe Files.size(zip)

            // and the upload selected what it stored, which is what decides the bytes the service
            // runs - without it the rollout below would carry no archive at all
            val configured = api.get("/api/v1/services/java-spring/${service["id"].asText()}").successful().json()
            configured["artifact"].asText() shouldBe uploaded["id"].asText()

            val environment = defaultEnvironment(api)
            val deployment =
                mapper.readTree(
                    cli
                        .json(
                            "services",
                            "deploy",
                            "--service-name",
                            name,
                            "--environment",
                            environment["name"].asText(),
                            "--server-type",
                            serverTypeName,
                        ).successful()
                        .stdout,
                )

            // What the CLI answered is the response of the api, so the wait reads it as the http
            // path's own deployment - which is the point of `--format json`.
            val deployed = awaitDeployed(api, registered.tenant, service, environment, deployment)

            // The point of the whole path: the archive the CLI uploaded is not just on the machine,
            // it is running. It took a few seconds after the roles finished for spring to boot.
            val address = deployed.server.ipAddressV4.shouldNotBeNull()
            await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
                runCatching { httpGet("http://$address:$APPLICATION_PORT/") }.getOrNull()?.statusCode() == 200
            }
            visits(address) shouldBeGreaterThan 0

            // and the controller reaches the same application over its own health check
            awaitDeploymentHealthy(deployed)

            api.verifyNoActivityLogErrors()

            // The way back, asked for over http: the CLI has no delete, and what it rolled out has
            // to come off the machine again either way.
            deleteDeployment(api, deployed)
            awaitApplicationGone(address)

            // and the delete is on the log as cleanly as the rollout was
            api.verifyNoActivityLogErrors()
        }

        /** One visit, as the example reports it when the page is asked for as json. */
        private fun visits(address: String): Long =
            mapper
                .readTree(
                    httpGet("http://$address:$APPLICATION_PORT/", accept = "application/json").body(),
                )["visited"]
                .asLong()

        /**
         * The application no longer answers on its port: the java_service role stopped its unit and
         * took it away, so the port is closed - a connection is refused, not answered with an error.
         */
        private fun awaitApplicationGone(address: String) {
            await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
                runCatching { httpGet("http://$address:$APPLICATION_PORT/") }.isFailure
            }
        }
    }
