package de.solidblocks.cloud.controller

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.ApiClient
import de.solidblocks.cloud.controller.testsupport.IntegrationAuth
import de.solidblocks.cloud.controller.testsupport.RealSecurityTestConfiguration
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import de.solidblocks.cloud.controller.testsupport.provisionTenant
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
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
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.UUID

/**
 * What the real filter chain does with a request that should not get through. Every call goes over
 * http against the application's own [de.solidblocks.cloud.backend.security.SecurityConfig]; the
 * only thing standing in for keycloak is where the decoder fetches its keys (see [IntegrationAuth]).
 */
@SpringBootTest(
    classes = [BackendServiceTestConfiguration::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
)
@ActiveProfiles(TEST_PROFILE)
@Import(RealSecurityTestConfiguration::class)
@DisableJobs
@ExtendWith(ModelTestbedExtension::class)
class ApiAuthenticationTest
    @Autowired
    constructor(
        @param:LocalServerPort private val port: Int,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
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

            private const val CLI_CLIENT_ID = "blcks-cli"
        }

        private fun tenantApi(): ApiClient {
            val subject = UUID.randomUUID().toString()
            val tenant = provisionTenant(tenantProvisioner, tenantService, subject = subject)
            val token = IntegrationAuth.tenantToken(subject, tenant.name.name, ISSUER, CLIENT_ID)
            return ApiClient("http://localhost:$port", "Bearer $token")
        }

        @Test
        fun `a tenant token is refused for the admin api`() {
            tenantApi().get("/api/v1/admin/server-types").status shouldBe 403
        }

        @Test
        fun `an unsigned token is refused`() {
            ApiClient("http://localhost:$port", "Bearer not-a-token").get("/api/v1/environments").status shouldBe 401
        }

        @Test
        fun `a token signed for another issuer is refused`() {
            val subject = UUID.randomUUID().toString()
            val tenant = provisionTenant(tenantProvisioner, tenantService, subject = subject)
            val token = IntegrationAuth.tenantToken(subject, tenant.name.name, "http://elsewhere/realms/blcks", CLIENT_ID)

            ApiClient("http://localhost:$port", "Bearer $token").get("/api/v1/environments").status shouldBe 401
        }

        /**
         * `blcks-cli auth login` signs in as its own keycloak client, so its tokens name that
         * client in `azp` rather than the console's. Without this the CLI signs in fine and is
         * then refused by every endpoint it calls.
         */
        @Test
        fun `a token minted for the cli client is accepted`() {
            val subject = UUID.randomUUID().toString()
            val tenant = provisionTenant(tenantProvisioner, tenantService, subject = subject)
            val token = IntegrationAuth.tenantToken(subject, tenant.name.name, ISSUER, CLI_CLIENT_ID)

            ApiClient("http://localhost:$port", "Bearer $token").get("/api/v1/environments").status shouldBe 200
        }

        @Test
        fun `a token minted for a client that is not ours is refused`() {
            val subject = UUID.randomUUID().toString()
            val tenant = provisionTenant(tenantProvisioner, tenantService, subject = subject)
            val token = IntegrationAuth.tenantToken(subject, tenant.name.name, ISSUER, "some-other-client")

            ApiClient("http://localhost:$port", "Bearer $token").get("/api/v1/environments").status shouldBe 401
        }

        /**
         * Keycloak signs ID and refresh tokens with the same realm key and the same `azp` as access
         * tokens; only the `typ` claim tells them apart (issue #306).
         */
        @Test
        fun `an id token is refused`() {
            typedTokenApi("ID").get("/api/v1/environments").status shouldBe 401
        }

        @Test
        fun `a refresh token is refused`() {
            typedTokenApi("Refresh").get("/api/v1/environments").status shouldBe 401
        }

        @Test
        fun `a token without a type is refused`() {
            typedTokenApi(null).get("/api/v1/environments").status shouldBe 401
        }

        @Test
        fun `the admin token opens the admin api`() {
            ApiClient("http://localhost:$port", "Admin ${IntegrationAuth.ADMIN_TOKEN}")
                .get("/api/v1/admin/server-types")
                .status shouldBe 200
        }

        /**
         * A tenant endpoint takes a `SolidblocksJwtPrincipal`, which the admin token is not. The
         * filter authenticates the admin api alone, so the request arrives unauthenticated rather
         * than reaching a handler that cannot be given its principal (issue #150).
         */
        @Test
        fun `the admin token is refused on a tenant endpoint`() {
            adminApi().get("/api/v1/environments").status shouldBe 401
        }

        @Test
        fun `the admin token is refused on the endpoints of a server`() {
            adminApi().post("/api/v1/ansible/events", emptyMap<String, String>()).status shouldBe 401
        }

        /** The probe answers every caller, and names none it cannot identify as a user. */
        @Test
        fun `the whoami probe reports the admin token as unauthenticated`() {
            val response = adminApi().get("/api/v1/whoami")

            response.status shouldBe 200
            response.json()["authenticated"].asBoolean() shouldBe false
        }

        /** The spec and the ui that renders it are the contract of the api, open to any caller. */
        @Test
        fun `the openapi spec and the swagger ui need no token`() {
            anonymousGet("/api-docs/core").statusCode() shouldBe 200
            anonymousGet("/api-docs/frontend").statusCode() shouldBe 200
            anonymousGet("/api-docs/swagger-config").statusCode() shouldBe 200
            anonymousGet("/swagger-ui/index.html").statusCode() shouldBe 200
            // springdoc answers the configured ui path with a redirect into the ui
            anonymousGet("/swagger-ui.html").statusCode() shouldBe 302
        }

        /** The old springdoc default is gone, not left as a second door. */
        @Test
        fun `the previous spec path is no longer served`() {
            anonymousGet("/v3/api-docs").statusCode() shouldBe 401
        }

        /** A client with an otherwise valid tenant token of the Keycloak token [type]. */
        private fun typedTokenApi(type: String?): ApiClient {
            val subject = UUID.randomUUID().toString()
            val tenant = provisionTenant(tenantProvisioner, tenantService, subject = subject)
            val token = IntegrationAuth.tenantToken(subject, tenant.name.name, ISSUER, CLIENT_ID, type = type)
            return ApiClient("http://localhost:$port", "Bearer $token")
        }

        private fun adminApi() = ApiClient("http://localhost:$port", "Admin ${IntegrationAuth.ADMIN_TOKEN}")

        /** A request with no Authorization header at all, which [ApiClient] cannot send. */
        private fun anonymousGet(path: String): HttpResponse<String> =
            HttpClient
                .newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .build()
                .send(
                    HttpRequest.newBuilder(URI.create("http://localhost:$port$path")).GET().build(),
                    HttpResponse.BodyHandlers.ofString(),
                )
    }
