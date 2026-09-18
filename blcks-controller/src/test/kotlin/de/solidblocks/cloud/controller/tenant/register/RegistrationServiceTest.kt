package de.solidblocks.cloud.controller.tenant.register

import de.solidblocks.base.BaseConstants
import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.anyArg
import de.solidblocks.cloud.controller.testsupport.capture
import de.solidblocks.cloud.controller.testsupport.eqArg
import de.solidblocks.cloud.controller.testsupport.stubFailingRegistrationEmail
import de.solidblocks.cloud.controller.testsupport.stubRegistration
import de.solidblocks.cloud.controller.testsupport.stubWorkingRegistrationEmail
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.keycloak.KeycloakManager
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired

@BackendServiceTest
@DisableJobs
class RegistrationServiceTest
    @Autowired
    constructor(
        private val registrationService: RegistrationService,
        private val tenantService: TenantService,
        private val userService: UserService,
        private val keycloakManager: KeycloakManager,
    ) {
        @Suppress("UNCHECKED_CAST")
        private fun attributesCaptor() = ArgumentCaptor.forClass(Map::class.java) as ArgumentCaptor<Map<String, String>>

        /**
         * The Keycloak manager is a mock the whole context shares, so a test that counts calls
         * would otherwise count the ones the test before it made, and a test that made the
         * activation email fail would leave it failing for the rest of them.
         */
        @BeforeEach
        fun forgetWhatOtherTestsDid() {
            clearInvocations(keycloakManager)
            keycloakManager.stubWorkingRegistrationEmail()
        }

        @Test
        fun `register stamps tenant and user metadata onto the keycloak group and user`() {
            val name = randomName("tenant")
            val email = "$name@example.com"
            val sub = keycloakManager.stubRegistration()

            registrationService.register(name, email)

            val tenant = tenantService.getByName(TenantName(name), adminPermissions())!!
            val user = userService.getBySub(sub)!!

            val userAttributes = attributesCaptor()
            verify(keycloakManager).createUser(eqArg(name), eqArg(email), capture(userAttributes))
            userAttributes.value shouldBe
                mapOf(
                    BaseConstants.userNameLabel to name,
                    BaseConstants.userResourceIdLabel to user.resourceId.id,
                )

            val groupAttributes = attributesCaptor()
            verify(keycloakManager).createGroup(eqArg(name), capture(groupAttributes))
            groupAttributes.value shouldBe
                mapOf(
                    BaseConstants.tenantNameLabel to name,
                    BaseConstants.tenantResourceIdLabel to tenant.resourceId.id,
                )
        }

        @Test
        fun `register stores the language on the keycloak user, which selects the language of its emails`() {
            val name = randomName("tenant")
            val email = "$name@example.com"
            keycloakManager.stubRegistration()

            registrationService.register(name, email, "de")

            val userAttributes = attributesCaptor()
            verify(keycloakManager).createUser(eqArg(name), eqArg(email), capture(userAttributes))
            userAttributes.value[RegistrationService.KEYCLOAK_LOCALE_ATTRIBUTE] shouldBe "de"
        }

        /** Same rule as the realm `password_policy`; keycloak would refuse these on create. */
        @Test
        fun `registerActive refuses a password the realm policy refuses before keycloak is touched`() {
            val name = randomName("tenant")
            val email = "$name@example.com"

            listOf("", "short", email.uppercase()).forEach { password ->
                val exception =
                    shouldThrow<ValidationErrorsException> {
                        registrationService.registerActive(name, email, password)
                    }
                exception.errors.map { it.code } shouldBe
                    listOf(if (password.isEmpty()) ErrorCodes.MISSING_PASSWORD else ErrorCodes.INVALID_PASSWORD)
            }

            verify(keycloakManager, never()).createActiveUser(eqArg(name), anyArg(), anyArg(), anyArg())
            tenantService.getByName(TenantName(name), adminPermissions()) shouldBe null
        }

        @Test
        fun `registerActive stamps tenant and user metadata onto the keycloak group and user`() {
            val name = randomName("tenant")
            val email = "$name@example.com"
            val sub = keycloakManager.stubRegistration()

            registrationService.registerActive(name, email, "password1-local")

            val tenant = tenantService.getByName(TenantName(name), adminPermissions())!!
            val user = userService.getBySub(sub)!!

            val userAttributes = attributesCaptor()
            verify(keycloakManager).createActiveUser(eqArg(name), eqArg(email), eqArg("password1-local"), capture(userAttributes))
            userAttributes.value shouldBe
                mapOf(
                    BaseConstants.userNameLabel to name,
                    BaseConstants.userResourceIdLabel to user.resourceId.id,
                )

            val groupAttributes = attributesCaptor()
            verify(keycloakManager).createGroup(eqArg(name), capture(groupAttributes))
            groupAttributes.value shouldBe
                mapOf(
                    BaseConstants.tenantNameLabel to name,
                    BaseConstants.tenantResourceIdLabel to tenant.resourceId.id,
                )
        }

        @Test
        fun `register refuses a name that starts with the reserved prefix before keycloak is touched`() {
            val name = "${TenantService.RESERVED_NAME_PREFIX}-tenant"

            shouldThrow<ValidationErrorsException> {
                registrationService.register(name, "$name@example.com")
            }

            // nothing to compensate: the name is refused in the validation phase. The mock is
            // shared by the tests of this class, so the name keeps the other registrations out.
            verify(keycloakManager, never()).createUser(eqArg(name), anyArg(), anyArg())
            tenantService.getByName(TenantName(name), adminPermissions()) shouldBe null
        }

        /**
         * The account is what the registration is for, and it is complete before the email is sent,
         * so a mail server that is down must not cost the caller the name and address they took.
         * Before the resend existed, the registration answered 500 and left both taken for good.
         */
        @Test
        fun `register keeps the account when the activation email cannot be sent`() {
            val name = randomName("tenant")
            val email = "$name@example.com"
            val sub = keycloakManager.stubRegistration()
            keycloakManager.stubFailingRegistrationEmail()

            val registration = registrationService.register(name, email)

            registration.activationEmailSent shouldBe false
            registration.user.email shouldBe email
            tenantService.getByName(TenantName(name), adminPermissions()).shouldNotBeNull()
            userService.getBySub(sub).shouldNotBeNull()
            verify(keycloakManager, never()).deleteUserAndGroup(anyArg(), anyArg())
        }

        @Test
        fun `the activation email is sent again to a user that has still to activate`() {
            val email = "${randomName("tenant")}@example.com"
            `when`(keycloakManager.findPendingActivation(eqArg(email))).thenReturn("the-subject")

            registrationService.resendActivationEmail(email) shouldBe true

            verify(keycloakManager).sendRegistrationEmail(eqArg("the-subject"))
        }

        /** Unknown here, or activated already: the same nothing, and the same answer. */
        @Test
        fun `no email is sent to an address that is not waiting for one`() {
            val email = "${randomName("tenant")}@example.com"
            `when`(keycloakManager.findPendingActivation(eqArg(email))).thenReturn(null)

            registrationService.resendActivationEmail(email) shouldBe false

            verify(keycloakManager, never()).sendRegistrationEmail(anyArg())
        }
    }
