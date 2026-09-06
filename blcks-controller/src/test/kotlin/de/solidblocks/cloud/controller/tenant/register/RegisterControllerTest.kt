package de.solidblocks.cloud.controller.tenant.register

import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.tenant.register.model.RegisterRequest
import de.solidblocks.cloud.controller.tenant.register.model.RegisterResponse
import de.solidblocks.cloud.controller.tenant.register.model.ResendActivationEmailRequest
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.anyArg
import de.solidblocks.cloud.controller.testsupport.eqArg
import de.solidblocks.cloud.controller.testsupport.stubFailingRegistrationEmail
import de.solidblocks.cloud.controller.testsupport.stubRegistration
import de.solidblocks.cloud.controller.testsupport.stubWorkingRegistrationEmail
import de.solidblocks.cloud.controller.utils.RateLimitedException
import de.solidblocks.cloud.model.randomName
import de.solidblocks.keycloak.KeycloakManager
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.mock.web.MockHttpServletRequest
import java.time.Duration

/**
 * The endpoint, with the real rate limiter behind it. Each test registers from an address of its
 * own, because the limiter is one bean for the whole context and counts what every test spends.
 */
@BackendServiceTest
@DisableJobs
class RegisterControllerTest
    @Autowired
    constructor(
        private val registerController: RegisterController,
        private val keycloakManager: KeycloakManager,
    ) {
        @BeforeEach
        fun forgetWhatOtherTestsDid() {
            clearInvocations(keycloakManager)
            keycloakManager.stubWorkingRegistrationEmail()
        }

        private fun from(address: String) = MockHttpServletRequest().apply { remoteAddr = address }

        /** Stubbed for each call: every registration needs a Keycloak subject of its own, because a user row holds it uniquely. */
        private fun register(
            address: String,
            name: String = randomName("tenant"),
        ): RegisterResponse {
            keycloakManager.stubRegistration()
            return registerController.register(from(address), RegisterRequest(name, "$name@example.com"))
        }

        @Test
        fun `a registration answers with the identity and a sent activation email`() {
            val name = randomName("tenant")

            val response = register("198.51.100.10", name)

            response.name shouldBe name
            response.email shouldBe "$name@example.com"
            response.activationEmailSent shouldBe true
        }

        @Test
        fun `a registration whose activation email failed is still a registration`() {
            keycloakManager.stubFailingRegistrationEmail()

            register("198.51.100.11").activationEmailSent shouldBe false
        }

        @Test
        fun `an address that registers too often is refused, and told how long to wait`() {
            val address = "198.51.100.12"

            repeat(REGISTRATIONS_PER_ADDRESS) { register(address) }

            shouldThrow<RateLimitedException> { register(address) }.retryAfter shouldBeGreaterThan Duration.ZERO
        }

        /**
         * The answer may not differ, because the endpoint is public: one that did would tell
         * anyone who asked which addresses have an account here.
         */
        @Test
        fun `the resend answers an address that is not waiting for an email like one that is`() {
            val waiting = "waiting@example.com"
            `when`(keycloakManager.findPendingActivation(eqArg(waiting))).thenReturn("the-subject")
            `when`(keycloakManager.findPendingActivation(eqArg("stranger@example.com"))).thenReturn(null)

            registerController.resendActivationEmail(from("198.51.100.13"), ResendActivationEmailRequest(waiting))
            registerController.resendActivationEmail(
                from("198.51.100.14"),
                ResendActivationEmailRequest("stranger@example.com"),
            )

            verify(keycloakManager).sendRegistrationEmail(eqArg("the-subject"))
            verify(keycloakManager, never()).sendRegistrationEmail(eqArg("stranger@example.com"))
        }

        @Test
        fun `an address that asks for the email too often is refused`() {
            val address = "198.51.100.15"
            `when`(keycloakManager.findPendingActivation(anyArg())).thenReturn(null)

            // a different address each time, so it is the caller's limit that is reached and not
            // the one that counts per address asked for
            repeat(RESENDS_PER_ADDRESS) {
                registerController.resendActivationEmail(from(address), ResendActivationEmailRequest("$it@example.com"))
            }

            shouldThrow<RateLimitedException> {
                registerController.resendActivationEmail(from(address), ResendActivationEmailRequest("last@example.com"))
            }
        }

        companion object {
            /** The defaults of [RegistrationProperties]; nothing in the test profile changes them. */
            private const val REGISTRATIONS_PER_ADDRESS = 5
            private const val RESENDS_PER_ADDRESS = 5
        }
    }
