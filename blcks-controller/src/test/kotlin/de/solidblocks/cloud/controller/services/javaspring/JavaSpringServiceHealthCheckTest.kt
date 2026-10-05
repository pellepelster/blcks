package de.solidblocks.cloud.controller.services.javaspring

import com.sun.net.httpserver.HttpServer
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringPort
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.FakeDeploymentHealthContext
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.net.InetSocketAddress
import java.net.ServerSocket

@BackendServiceTest
@DisableJobs
class JavaSpringServiceHealthCheckTest
    @Autowired
    constructor(
        private val javaSpringService: JavaSpringService,
    ) {
        private fun deployment(modelTestbed: ModelTestbed): DeploymentEntity {
            val fixture = modelTestbed.serviceFixture()
            return modelTestbed.deploymentsRepository.create(
                fixture.service.id,
                fixture.environment.id,
                adminPermissions(),
                version = 0,
            )
        }

        private fun configuration(vararg ports: JavaSpringPort) =
            mapOf<String, Any>(JavaSpringServiceConfig.PORTS to JavaSpringServiceConfig.portAttributes(ports.toList()))

        private fun <T> withHttpServer(
            status: Int = 200,
            block: (port: Int) -> T,
        ): T {
            val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
            server.createContext("/") { exchange ->
                exchange.sendResponseHeaders(status, -1)
                exchange.close()
            }
            server.start()

            return try {
                block(server.address.port)
            } finally {
                server.stop(0)
            }
        }

        private fun closedPort(): Int = ServerSocket(0).use { it.localPort }

        @Test
        fun `an application that answers an ok status is healthy`(modelTestbed: ModelTestbed) {
            val deployment = deployment(modelTestbed)

            withHttpServer { port ->
                val context =
                    FakeDeploymentHealthContext(
                        deployment,
                        configuration(JavaSpringPort(8080, "http")),
                        forwardTo = { port },
                    )

                javaSpringService.healthCheck(context) shouldBe HealthStatus.healthy
                context.forwarded shouldContainExactly listOf(8080)
            }
        }

        @Test
        fun `an application that answers a status outside the ok range is unhealthy`(modelTestbed: ModelTestbed) {
            val deployment = deployment(modelTestbed)

            listOf(404, 500, 503).forEach { status ->
                withHttpServer(status) { port ->
                    val context =
                        FakeDeploymentHealthContext(
                            deployment,
                            configuration(JavaSpringPort(8080, "http")),
                            forwardTo = { port },
                        )

                    javaSpringService.healthCheck(context) shouldBe HealthStatus.unhealthy
                }
            }
        }

        @Test
        fun `an application that answers nothing is unhealthy`(modelTestbed: ModelTestbed) {
            val deployment = deployment(modelTestbed)
            val closed = closedPort()

            val context =
                FakeDeploymentHealthContext(
                    deployment,
                    configuration(JavaSpringPort(8080, "http")),
                    forwardTo = { closed },
                )

            javaSpringService.healthCheck(context) shouldBe HealthStatus.unhealthy
        }

        @Test
        fun `every http port has to answer`(modelTestbed: ModelTestbed) {
            val deployment = deployment(modelTestbed)
            val closed = closedPort()

            withHttpServer { port ->
                val context =
                    FakeDeploymentHealthContext(
                        deployment,
                        configuration(JavaSpringPort(8080, "http"), JavaSpringPort(9090, "http")),
                        forwardTo = { remote -> if (remote == 8080) port else closed },
                    )

                javaSpringService.healthCheck(context) shouldBe HealthStatus.unhealthy
                context.forwarded shouldContainExactly listOf(8080, 9090)
            }
        }

        @Test
        fun `an application with no http port reports no health and probes nothing`(modelTestbed: ModelTestbed) {
            val deployment = deployment(modelTestbed)

            val context = FakeDeploymentHealthContext(deployment, configuration(JavaSpringPort(5000, "tcp")))

            javaSpringService.healthCheck(context) shouldBe HealthStatus.unknown
            context.forwarded.shouldContainExactly(emptyList())
        }
    }
