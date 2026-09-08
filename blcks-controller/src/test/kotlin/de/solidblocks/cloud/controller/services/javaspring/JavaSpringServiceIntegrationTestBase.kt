package de.solidblocks.cloud.controller.services.javaspring

import com.fasterxml.jackson.databind.ObjectMapper
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.testsupport.ApiClient
import de.solidblocks.cloud.controller.testsupport.ServiceDeploymentIntegrationTestBase
import de.solidblocks.cloud.model.ansible.AnsibleEventsRepository
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.infra.test.examples.JavaSpringExample
import de.solidblocks.keycloak.KeycloakManager
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.until
import org.awaitility.kotlin.withPollInterval
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration.ofMinutes
import java.time.Duration.ofSeconds

/**
 * Walks the whole java-spring path over http with the archive `contrib/examples/java-spring`
 * produces: create the service, upload its distribution, select it and deploy it. The tenant, the
 * provider and the machine are [ServiceDeploymentIntegrationTestBase]'s, and what differs per
 * provider is the subclass's.
 */
abstract class JavaSpringServiceIntegrationTestBase(
    port: Int,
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
        /**
         * Built by the example's own gradle build, so it is a real distribution rather than a
         * hand-assembled zip - which is the point of uploading it here.
         */
        private fun exampleDistZip(): Path = JavaSpringExample.ensureBuilt().distZip
    }

    /**
     * Runs once the application answers, for what only this provider's setup can verify. Takes the
     * tenant's client as well as the deployment, because a provider also verifies what the api
     * reports, the activity log included.
     */
    protected open fun verifyDeployed(
        api: ApiClient,
        deployment: DeploymentEntity,
        server: BaseServerEntity,
    ) {
    }

    /**
     * What this provider's setup pins on the service beside the distribution. Empty by default; a
     * provider whose [verifyDeployed] asserts what an exporter shipped turns that exporter on here,
     * because the deployment pins the configuration it is given and nothing enables it later.
     */
    protected open fun serviceConfiguration(): Map<String, Any> = emptyMap()

    @Test
    fun `a java-spring service is created, given its distribution and deployed`() {
        val registered = registerTenant()
        val api = tenantApi(registered)

        seedProvider(adminApi())
        seedServerTypes(adminApi())

        // create the service
        val service = api.post("/api/v1/services/java-spring", mapOf("name" to randomName("app"))).successful().json()
        service["type"].asText() shouldBe "java-spring"
        val serviceId = service["id"].asText()

        // upload the distribution the example project builds
        val zip = exampleDistZip()
        val uploaded =
            api
                .postFile(
                    "/api/v1/services/$serviceId/artifacts/${ArtifactType.JavaSpringJar.artifactName}",
                    partName = "file",
                    filename = "dist.zip",
                    contentType = "application/zip",
                    bytes = Files.readAllBytes(zip),
                ).successful()
                .json()
        uploaded["filename"].asText() shouldBe "dist.zip"
        uploaded["generation"].asInt() shouldBe 1
        uploaded["sizeBytes"].asLong() shouldBe Files.size(zip)

        // selecting is what decides the bytes the service runs, and what validates them:
        // a distribution archive is accepted, so this is also the layout check
        val updated =
            api
                .put(
                    "/api/v1/services/java-spring/$serviceId",
                    mapOf("artifact" to uploaded["id"].asText()) + serviceConfiguration(),
                ).successful()
                .json()
        updated["artifact"].asText() shouldBe uploaded["id"].asText()

        val deployed = deploy(api, registered.tenant, service)

        // The point of the whole path: the uploaded distribution is not just on the machine,
        // it is running. The java_service role installed it under the service and started it,
        // so the example answers on its port - and it took a few seconds after the role
        // finished for spring to finish booting.
        val address = deployed.server.ipAddressV4.shouldNotBeNull()
        await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
            runCatching { httpGet("http://$address:8080/") }.getOrNull()?.statusCode() == 200
        }
        // Asked for as json: the page is what the example shows a person, and its wording is
        // the example's business rather than this test's.
        val visit = ObjectMapper().readTree(httpGet("http://$address:8080/", accept = "application/json").body())
        visit["visited"].asLong() shouldBeGreaterThan 0

        // And the controller reaches the same application the way its own health check does -
        // over an ssh session to the machine and a forwarded port, not over the address this
        // test dials directly.
        awaitDeploymentHealthy(deployed)

        verifyDeployed(api, deployed.deployment, deployed.server)

        // And the way back: the delete takes the application off the machine again, and the
        // deployment is history once it did. The activity log is not asserted after it: stopping
        // the application is an induced failure, and health and provisioner transitions that
        // follow one are recorded as errors - see [verifyNoActivityLogErrors].
        deleteDeployment(api, deployed)
        awaitApplicationGone(address)
    }

    /**
     * The application no longer answers on its port: the java_service role stopped its unit and
     * took it away, so the port is closed - a connection is refused, not answered with an error.
     */
    protected fun awaitApplicationGone(address: String) {
        await atMost ofMinutes(2) withPollInterval ofSeconds(5) until {
            runCatching { httpGet("http://$address:8080/") }.isFailure
        }
    }
}
