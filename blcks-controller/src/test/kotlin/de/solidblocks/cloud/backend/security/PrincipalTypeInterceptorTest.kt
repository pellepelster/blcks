package de.solidblocks.cloud.backend.security

import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.controller.testsupport.ClearSecurityContextExtension
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.authentication.AbstractAuthenticationToken
import org.springframework.security.core.Authentication
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.method.HandlerMethod
import java.util.UUID

@ExtendWith(ClearSecurityContextExtension::class)
class PrincipalTypeInterceptorTest {
    private val interceptor = PrincipalTypeInterceptor()

    private val jwtPrincipal =
        SolidblocksJwtPrincipal(
            subject = UUID.randomUUID().toString(),
            email = "user@blcks.local",
            groups = listOf("/acme"),
            tenant = TenantId(UUID.randomUUID()),
            tenantName = TenantName("acme"),
        )

    /** A handler stands in for a controller: the parameters are what the interceptor reads. */
    class TestController {
        fun tenantEndpoint(
            @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        ) = principal

        fun nullableEndpoint(
            @AuthenticationPrincipal principal: SolidblocksJwtPrincipal?,
        ) = principal

        fun serverEndpoint(
            @AuthenticationPrincipal principal: SolidblocksServerPrincipal,
        ) = principal

        fun publicEndpoint(name: String) = name
    }

    @Test
    fun `denies the admin principal on a handler asking for a jwt principal`() {
        SecurityContextHolder.getContext().authentication = SolidblocksAdminAuthenticationToken()

        shouldThrow<AccessDeniedException> { preHandle("tenantEndpoint", SolidblocksJwtPrincipal::class.java) }
    }

    @Test
    fun `denies a jwt principal on a handler asking for a server principal`() {
        SecurityContextHolder.getContext().authentication = authentication(jwtPrincipal)

        shouldThrow<AccessDeniedException> { preHandle("serverEndpoint", SolidblocksServerPrincipal::class.java) }
    }

    @Test
    fun `names the type of the caller and nothing about the caller itself`() {
        SecurityContextHolder.getContext().authentication = authentication(jwtPrincipal)

        val message =
            shouldThrow<AccessDeniedException> {
                preHandle("serverEndpoint", SolidblocksServerPrincipal::class.java)
            }.message ?: ""

        message shouldNotContain jwtPrincipal.email
        message shouldNotContain jwtPrincipal.subject
    }

    @Test
    fun `lets the principal the handler asks for through`() {
        SecurityContextHolder.getContext().authentication = authentication(jwtPrincipal)

        preHandle("tenantEndpoint", SolidblocksJwtPrincipal::class.java) shouldBe true
    }

    /**
     * The whoami probe declares a nullable principal and answers for a caller it cannot identify,
     * so a mismatch there is the handler's own to make sense of.
     */
    @Test
    fun `leaves a nullable principal parameter to the handler`() {
        SecurityContextHolder.getContext().authentication = SolidblocksAdminAuthenticationToken()

        shouldNotThrowAny { preHandle("nullableEndpoint", SolidblocksJwtPrincipal::class.java) }
    }

    @Test
    fun `passes a handler that asks for no principal`() {
        SecurityContextHolder.getContext().authentication = SolidblocksAdminAuthenticationToken()

        preHandle("publicEndpoint", String::class.java) shouldBe true
    }

    @Test
    fun `passes an unauthenticated request, which the authorization rules answer`() {
        preHandle("tenantEndpoint", SolidblocksJwtPrincipal::class.java) shouldBe true
    }

    private fun authentication(principal: SolidblocksPrincipal): Authentication =
        object : AbstractAuthenticationToken(emptyList()) {
            init {
                isAuthenticated = true
            }

            override fun getCredentials(): Any? = null

            override fun getPrincipal(): Any = principal
        }

    private fun preHandle(
        method: String,
        parameterType: Class<*>,
    ): Boolean {
        val controller = TestController()
        val handler = HandlerMethod(controller, TestController::class.java.getMethod(method, parameterType))
        return interceptor.preHandle(MockHttpServletRequest(), MockHttpServletResponse(), handler)
    }
}
