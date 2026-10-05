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

@ActiveProfiles(TEST_PROFILE)
@SpringBootTest(
    classes = [BackendServiceTestConfiguration::class],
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
            @JvmStatic
            @DynamicPropertySource
            fun ports(registry: DynamicPropertyRegistry) {
                LibVirtStack.properties(registry, BlcksCli.LOCAL_PORT)
            }

            private const val ARCHIVE = "java-spring-wuphf.zip"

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

        override fun destroyMachine(name: String) = libvirt.destroy(name)

        @Test
        fun `an archive is uploaded and the service deployed from the command line`() {
            val registered = registerTenant()
            val api = tenantApi(registered)

            val cli = BlcksCliSession({ tenantToken(registered, CLI_CLIENT_ID) })

            seedProvider(adminApi())
            seedServerTypes(adminApi())

            val name = randomName("app")
            val service = api.post("/api/v1/services/java-spring", mapOf("name" to name)).successful().json()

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

            val deployed = awaitDeployed(api, registered.tenant, service, environment, deployment)

            val address = deployed.server.ipAddressV4.shouldNotBeNull()
            await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
                runCatching { httpGet("http://$address:$APPLICATION_PORT/") }.getOrNull()?.statusCode() == 200
            }
            visits(address) shouldBeGreaterThan 0

            awaitDeploymentHealthy(deployed)

            api.verifyNoActivityLogErrors()

            deleteDeployment(api, deployed)
            awaitApplicationGone(address)

            api.verifyNoActivityLogErrors()
        }

        private fun visits(address: String): Long =
            mapper
                .readTree(
                    httpGet("http://$address:$APPLICATION_PORT/", accept = "application/json").body(),
                )["visited"]
                .asLong()

        private fun awaitApplicationGone(address: String) {
            await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
                runCatching { httpGet("http://$address:$APPLICATION_PORT/") }.isFailure
            }
        }
    }
