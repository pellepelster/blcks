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
class AnsibleApiTokenAuthenticationFilterTest {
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
            `when`(it.resolveApiSecret("s3cret")).thenReturn(server)
        }

    private val filter = AnsibleApiTokenAuthenticationFilter(serverService)

    @Test
    fun `authenticates the server principal when the token resolves on the events endpoint`() {
        val authentication = authenticate("Ansible s3cret")

        authentication.shouldNotBeNull()
        val token = authentication.shouldBeInstanceOf<SolidblocksAnsibleAuthenticationToken>()
        token.principal shouldBe SolidblocksAnsiblePrincipal(server.id, server.name)
        token.authorities.map { it.authority } shouldBe listOf("ROLE_ANSIBLE")
    }

    @Test
    fun `leaves the context unauthenticated when the token does not resolve to a server`() {
        authenticate("Ansible wrong") shouldBe null
    }

    @Test
    fun `does not authenticate any other path even with a valid token`() {
        authenticate("Ansible s3cret", uri = "/api/v1/servers") shouldBe null
    }

    @Test
    fun `does not authenticate any other method even with a valid token`() {
        authenticate("Ansible s3cret", method = "GET") shouldBe null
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
        uri: String = AnsibleApiTokenAuthenticationFilter.EVENTS_PATH,
    ) = MockHttpServletRequest(method, uri)
        .apply { header?.let { addHeader(HttpHeaders.AUTHORIZATION, it) } }
        .also { filter.doFilter(it, MockHttpServletResponse(), MockFilterChain()) }
        .let { SecurityContextHolder.getContext().authentication }
}
