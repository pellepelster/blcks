package de.solidblocks.cloud.backend.environment

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.backend.server.ServerView
import de.solidblocks.cloud.controller.service.ServiceCapabilities
import de.solidblocks.cloud.controller.service.ServiceManagerRegistry
import de.solidblocks.cloud.controller.testsupport.TestEntities
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.references.ServerEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.ServerStatus
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

/**
 * How the environment's machines and its rollouts are put together for the console's "Active
 * deployments" tab: every machine is answered, with or without a service on it, and no active
 * deployment is dropped by the grouping.
 *
 * Mocks rather than the database, because what is under test is the grouping alone; the reads it
 * groups have their own tests.
 */
class EnvironmentsControllerActiveDeploymentsTest {
    private val environmentService = mock(EnvironmentService::class.java)
    private val serverService = mock(ServerService::class.java)
    private val deploymentService = mock(DeploymentService::class.java)
    private val serviceManagerRegistry = mock(ServiceManagerRegistry::class.java)

    private val controller =
        EnvironmentsController(environmentService, serverService, deploymentService, serviceManagerRegistry)

    private val principal =
        SolidblocksJwtPrincipal(
            subject = "sub-1",
            email = "someone@example.com",
            groups = listOf("/acme"),
            tenant = TenantId(UUID.randomUUID()),
            tenantName = TenantName("acme"),
        )

    private val permissions = principal.permissions()

    private val environmentId = TestEntities.ENVIRONMENT.id

    private val web = server("web-1")
    private val db = server("db-1")

    @Test
    fun `answers every machine of the environment with the services deployed on it`() {
        val shop = deployment("shop", web)
        val orders = deployment("orders", web)
        val postgres = deployment("postgres", db)
        stub(servers = listOf(web, db), deployments = listOf(orders, postgres, shop))

        val response = controller.activeDeployments(principal, environmentId.uuid)

        response.servers shouldHaveSize 2
        response.servers[0].server.name shouldBe "web-1"
        // by service name, so the console renders a group in an order it can rely on
        response.servers[0].deployments.map { it.service.name } shouldBe listOf("orders", "shop")
        response.servers[1].deployments.map { it.service.name } shouldBe listOf("postgres")
        response.withoutServer.shouldBeEmpty()
    }

    /** An idle machine is part of the environment, so it is answered rather than left out. */
    @Test
    fun `answers a machine that nothing is deployed on`() {
        stub(servers = listOf(web, db), deployments = listOf(deployment("shop", web)))

        val response = controller.activeDeployments(principal, environmentId.uuid)

        response.servers shouldHaveSize 2
        response.servers[1].server.name shouldBe "db-1"
        response.servers[1].deployments.shouldBeEmpty()
    }

    /** A pages service owns no machine; the grouping keeps it rather than dropping the rollout. */
    @Test
    fun `answers a deployment that runs on no machine separately`() {
        val website = deployment("website", server = null)
        stub(servers = listOf(web), deployments = listOf(deployment("shop", web), website))

        val response = controller.activeDeployments(principal, environmentId.uuid)

        response.servers
            .single()
            .deployments
            .map { it.service.name } shouldBe listOf("shop")
        response.withoutServer.map { it.service.name } shouldBe listOf("website")
    }

    /**
     * A deployment whose machine is gone from the environment is still active, so it is answered
     * beside the ones that own no machine: a rollout the grouping cannot place is never dropped.
     */
    @Test
    fun `answers a deployment whose machine the environment no longer lists`() {
        stub(servers = listOf(web), deployments = listOf(deployment("orders", db)))

        val response = controller.activeDeployments(principal, environmentId.uuid)

        response.servers
            .single()
            .deployments
            .shouldBeEmpty()
        response.withoutServer.map { it.service.name } shouldBe listOf("orders")
    }

    /** An environment the caller cannot see is an environment that is not there. */
    @Test
    fun `an environment the caller cannot see is not found`() {
        val unknown = UUID.randomUUID()
        `when`(environmentService.get(EnvironmentId(unknown), permissions)).thenReturn(null)

        shouldThrow<ResponseStatusException> {
            controller.activeDeployments(principal, unknown)
        }.statusCode shouldBe HttpStatus.NOT_FOUND
    }

    private fun stub(
        servers: List<EnvironmentServerEntity>,
        deployments: List<DeploymentEntity>,
    ) {
        `when`(environmentService.get(environmentId, permissions)).thenReturn(TestEntities.ENVIRONMENT)
        `when`(serverService.list(environmentId, permissions)).thenReturn(servers.map { view(it) })
        `when`(deploymentService.listActive(environmentId, permissions)).thenReturn(deployments)
        `when`(serviceManagerRegistry.capabilities(TestEntities.SERVICE_REFERENCE.type))
            .thenReturn(ServiceCapabilities.UNKNOWN_TYPE)
    }

    private fun server(name: String) =
        EnvironmentServerEntity(
            ServerId(UUID.randomUUID()),
            ServerResourceId(name),
            ServerName(name),
            TestEntities.SERVER_TYPE_REFERENCE,
            null,
            null,
            TestEntities.ENVIRONMENT_REFERENCE,
        )

    private fun view(server: EnvironmentServerEntity) =
        ServerView(
            server = server,
            serverType = TestEntities.SERVER_TYPE,
            environment = TestEntities.ENVIRONMENT,
            status = ServerStatus.idle,
            health = HealthStatus.healthy,
        )

    /** A rollout of [service], on [server] or on none at all, as a pages deployment is. */
    private fun deployment(
        service: String,
        server: EnvironmentServerEntity?,
    ): DeploymentEntity {
        val id = DeploymentId(UUID.randomUUID())
        return TestEntities.DEPLOYMENT.copy(
            id = id,
            resourceId = DeploymentResourceId(service),
            service =
                ServiceEntityReference(
                    TestEntities.SERVICE_REFERENCE.id,
                    TestEntities.SERVICE_REFERENCE.resourceId,
                    ServiceName(service),
                    TestEntities.SERVICE_REFERENCE.type,
                    TestEntities.SERVICE_REFERENCE.version,
                    TestEntities.SERVICE_REFERENCE.resourceGroup,
                ),
            instances =
                server?.let {
                    listOf(
                        TestEntities.DEPLOYMENT.instances
                            .single()
                            .copy(server = ServerEntityReference(it.id, it.resourceId, it.name)),
                    )
                } ?: emptyList(),
        )
    }
}
