package de.solidblocks.cloud.backend.security

import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServerTypeId
import de.solidblocks.base.entities.ServerTypeName
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.testsupport.ClearSecurityContextExtension
import de.solidblocks.cloud.model.references.ServerTypeEntityReference
import de.solidblocks.cloud.model.servers.ServerEntity
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.http.HttpHeaders
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder
import java.util.UUID

@ExtendWith(ClearSecurityContextExtension::class)
class ServerApiTokenAuthenticationFilterTest {
    private val server =
        ServerEntity(
            ServerId(UUID.randomUUID()),
            ServerResourceId("srv12345"),
            ServerName("web-1"),
            ServerTypeEntityReference(ServerTypeId(UUID.randomUUID()), ServerTypeName("cx21")),
            null,
            null,
        )

    private val serverService =
        mock(ServerService::class.java).also {
            `when`(it.resolveApiToken("srv12345:s3cret")).thenReturn(server)
        }

    private val filter = ServerApiTokenAuthenticationFilter(serverService)

    @Test
    fun `authenticates the server principal when the token resolves on the events endpoint`() {
        val authentication = authenticate("Server srv12345:s3cret")

        authentication.shouldNotBeNull()
        val token = authentication.shouldBeInstanceOf<SolidblocksServerAuthenticationToken>()
        token.principal shouldBe SolidblocksServerPrincipal(server.id, server.name)
        token.authorities.map { it.authority } shouldBe listOf("ROLE_SERVER")
    }

    @Test
    fun `leaves the context unauthenticated when the token does not resolve to a server`() {
        authenticate("Server srv12345:wrong") shouldBe null
    }

    @Test
    fun `authenticates each path the api secret of a server opens`() {
        ServerApiTokenAuthenticationFilter.SERVER_PATHS.forEach { path ->
            authenticate("Server srv12345:s3cret", uri = path).shouldNotBeNull()
        }
    }

    /** What the secret opens, written out: a path added to the filter must be a deliberate one. */
    @Test
    fun `the api secret of a server opens the ansible events and the two syft reports, and nothing else`() {
        ServerApiTokenAuthenticationFilter.SERVER_PATHS shouldBe
            setOf(
                "/api/v1/ansible/events",
                "/api/v1/syft/reports/cyclonedx",
                "/api/v1/syft/reports/spdx",
            )
    }

    @Test
    fun `does not authenticate any other path even with a valid token`() {
        listOf(
            "/api/v1/servers",
            "/api/v1/admin/tenants",
            // the prefix of the report paths is not itself one of them
            "/api/v1/syft/reports",
            "/api/v1/syft/reports/cyclonedx/more",
        ).forEach { authenticate("Server srv12345:s3cret", uri = it) shouldBe null }
    }

    @Test
    fun `does not authenticate any other method even with a valid token`() {
        authenticate("Server srv12345:s3cret", method = "GET") shouldBe null
    }

    @Test
    fun `ignores bearer and admin tokens so they fall through to their own handling`() {
        authenticate("Bearer s3cret") shouldBe null
        authenticate("Admin s3cret") shouldBe null
    }

    @Test
    fun `leaves the context unauthenticated when no authorization header is present`() {
        authenticate(null) shouldBe null
    }

    private fun authenticate(
        header: String?,
        method: String = "POST",
        uri: String = ServerApiTokenAuthenticationFilter.EVENTS_PATH,
    ) = MockHttpServletRequest(method, uri)
        .apply { header?.let { addHeader(HttpHeaders.AUTHORIZATION, it) } }
        .also { filter.doFilter(it, MockHttpServletResponse(), MockFilterChain()) }
        .let { SecurityContextHolder.getContext().authentication }
}
