package de.solidblocks.cloud.backend.security

import de.solidblocks.cloud.backend.server.ServersService
import de.solidblocks.cloud.model.entities.NamedEntityReference
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServerName
import de.solidblocks.cloud.model.entities.ServerResourceId
import de.solidblocks.cloud.model.entities.ServerTypeId
import de.solidblocks.cloud.model.entities.ServerTypeName
import de.solidblocks.cloud.model.servers.ServerEntity
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.http.HttpHeaders
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder
import java.util.UUID

class AnsibleApiTokenAuthenticationFilterTest {
    private val server =
        ServerEntity(
            ServerId(UUID.randomUUID()),
            ServerResourceId("srv12345"),
            ServerName("web-1"),
            NamedEntityReference(ServerTypeId(UUID.randomUUID()), ServerTypeName("cx21")),
            null,
            null,
        )

    private val serversService =
        mock(ServersService::class.java).also {
            `when`(it.resolveApiSecret("s3cret")).thenReturn(server)
        }

    private val filter = AnsibleApiTokenAuthenticationFilter(serversService)

    @AfterEach
    fun clearContext() {
        SecurityContextHolder.clearContext()
    }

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
