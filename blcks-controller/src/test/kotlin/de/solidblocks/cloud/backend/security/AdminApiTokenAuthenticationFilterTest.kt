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

    private fun authenticate(header: String?) =
        MockHttpServletRequest()
            .apply { header?.let { addHeader(HttpHeaders.AUTHORIZATION, it) } }
            .also { filter.doFilter(it, MockHttpServletResponse(), MockFilterChain()) }
            .let { SecurityContextHolder.getContext().authentication }
}
