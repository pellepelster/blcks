package de.solidblocks.cloud.backend.security

import de.solidblocks.cloud.controller.testsupport.ClearSecurityContextExtension
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.http.HttpHeaders
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder

@ExtendWith(ClearSecurityContextExtension::class)
class AdminApiTokenAuthenticationFilterTest {
    private val filter = AdminApiTokenAuthenticationFilter(AdminApiToken("s3cret"))

    @Test
    fun `authenticates the admin principal when the token matches`() {
        val authentication = authenticate("Admin s3cret")

        authentication.shouldNotBeNull()
        authentication.shouldBeInstanceOf<SolidblocksAdminAuthenticationToken>()
        authentication.principal shouldBe SolidblocksAdminPrincipal
    }

    @Test
    fun `leaves the context unauthenticated when the token does not match`() {
        authenticate("Admin wrong") shouldBe null
    }

    @Test
    fun `ignores a bearer token so it falls through to the jwt resource server`() {
        authenticate("Bearer s3cret") shouldBe null
    }

    @Test
    fun `leaves the context unauthenticated when no authorization header is present`() {
        authenticate(null) shouldBe null
    }

    @Test
    fun `the admin token opens the admin api, and nothing else`() {
        AdminApiTokenAuthenticationFilter.ADMIN_PATHS shouldBe "/api/v1/admin/**"
    }

    @Test
    fun `authenticates the bare admin api path the rule also covers`() {
        authenticate("Admin s3cret", uri = "/api/v1/admin").shouldNotBeNull()
    }

    @Test
    fun `authenticates every method on a path below the admin api`() {
        listOf("GET", "POST", "PUT", "DELETE").forEach { method ->
            authenticate("Admin s3cret", method = method, uri = "/api/v1/admin/tenants").shouldNotBeNull()
        }
    }

    @Test
    fun `does not authenticate a tenant path even with a valid token`() {
        listOf(
            "/api/v1/environments",
            "/api/v1/servers",
            "/api/v1/whoami",
            "/api/v1/adminish/tenants",
        ).forEach { authenticate("Admin s3cret", uri = it) shouldBe null }
    }

    private fun authenticate(
        header: String?,
        method: String = "GET",
        uri: String = "/api/v1/admin/whoami",
    ) = MockHttpServletRequest(method, uri)
        .apply { header?.let { addHeader(HttpHeaders.AUTHORIZATION, it) } }
        .also { filter.doFilter(it, MockHttpServletResponse(), MockFilterChain()) }
        .let { SecurityContextHolder.getContext().authentication }
}
