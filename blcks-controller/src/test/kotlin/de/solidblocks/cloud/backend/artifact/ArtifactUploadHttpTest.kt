package de.solidblocks.cloud.backend.artifact

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.service.executableJarBytes
import de.solidblocks.cloud.controller.services.javaspring.JavaSpringController
import de.solidblocks.cloud.controller.services.javaspring.JavaSpringService.Companion.MAX_JAR_SIZE_BYTES
import de.solidblocks.cloud.controller.services.javaspring.model.CreateJavaSpringRequest
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.ApiClient
import de.solidblocks.cloud.controller.testsupport.IntegrationAuth
import de.solidblocks.cloud.controller.testsupport.RealSecurityTestConfiguration
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import de.solidblocks.cloud.controller.testsupport.provisionTenant
import de.solidblocks.cloud.controller.testsupport.tenantPrincipal
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.net.Socket
import java.util.UUID

/**
 * The upload endpoint over http, with the real multipart resolution: a too large upload must be
 * refused from its headers, before the client sends the body (issue #302).
 *
 * The multipart ceiling is raised above the java-spring jar limit. Tomcat refuses a request past
 * the ceiling from its `Content-Length` by itself, so with an equal ceiling the test cannot show
 * that the artifact option's limit is applied early.
 */
@SpringBootTest(
    classes = [BackendServiceTestConfiguration::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "spring.servlet.multipart.max-file-size=2GB",
        "spring.servlet.multipart.max-request-size=2GB",
    ],
)
@ActiveProfiles(TEST_PROFILE)
@Import(RealSecurityTestConfiguration::class)
@DisableJobs
@ExtendWith(ModelTestbedExtension::class)
class ArtifactUploadHttpTest
    @Autowired
    constructor(
        @param:LocalServerPort private val port: Int,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
        private val javaSpringController: JavaSpringController,
    ) {
        companion object {
            @JvmStatic
            @DynamicPropertySource
            fun authProperties(registry: DynamicPropertyRegistry) {
                registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri") { IntegrationAuth.jwkSetUri() }
                registry.add("solidblocks.admin.token") { IntegrationAuth.ADMIN_TOKEN }
            }

            private const val ISSUER = "http://localhost:8081/realms/blcks"

            private const val CLIENT_ID = "blcks-frontend"

            private const val SOCKET_TIMEOUT_MILLIS = 10_000
        }

        /** The bearer token of a new tenant, and the upload path of a new java-spring service of it. */
        private fun upload(): Pair<String, String> {
            val subject = UUID.randomUUID().toString()
            val tenant = provisionTenant(tenantProvisioner, tenantService, subject = subject)
            val service = javaSpringController.create(tenantPrincipal(tenant, subject), CreateJavaSpringRequest(randomName("upload")))
            val token = IntegrationAuth.tenantToken(subject, tenant.name.name, ISSUER, CLIENT_ID)
            return "Bearer $token" to "/api/v1/services/${service.id}/artifacts/${ArtifactType.JavaSpringJar.artifactName}"
        }

        @Test
        fun `an upload within the limit is stored`() {
            val (authorization, path) = upload()

            ApiClient("http://localhost:$port", authorization)
                .postFile(path, "file", "app.jar", "application/java-archive", executableJarBytes())
                .status shouldBe 201
        }

        /**
         * Only the headers are sent. The server can answer only if it does not wait for the body, so
         * a server that spools the body first times out the socket read.
         */
        @Test
        fun `an upload declared larger than the limit is refused before its body is sent`() {
            val (authorization, path) = upload()

            statusOfHeadersOnly(
                path,
                authorization,
                "Content-Length: ${MAX_JAR_SIZE_BYTES + ArtifactsController.MULTIPART_OVERHEAD_BYTES + 1}",
            ) shouldBe
                413
        }

        @Test
        fun `a chunked upload is refused`() {
            val (authorization, path) = upload()

            statusOfHeadersOnly(path, authorization, "Transfer-Encoding: chunked") shouldBe 411
        }

        private fun statusOfHeadersOnly(
            path: String,
            authorization: String,
            lengthHeader: String,
        ): Int =
            Socket("localhost", port).use { socket ->
                socket.soTimeout = SOCKET_TIMEOUT_MILLIS
                val request =
                    "POST $path HTTP/1.1\r\n" +
                        "Host: localhost:$port\r\n" +
                        "Authorization: $authorization\r\n" +
                        "Content-Type: multipart/form-data; boundary=boundary\r\n" +
                        "$lengthHeader\r\n" +
                        "Connection: close\r\n" +
                        "\r\n"
                socket.getOutputStream().apply {
                    write(request.toByteArray())
                    flush()
                }

                val statusLine = socket.getInputStream().bufferedReader().readLine()
                statusLine.split(" ")[1].toInt()
            }
    }
