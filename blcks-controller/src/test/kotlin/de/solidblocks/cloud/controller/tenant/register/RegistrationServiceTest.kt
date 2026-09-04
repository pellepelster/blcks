package de.solidblocks.cloud.controller.tenant.register

import de.solidblocks.base.BaseConstants
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.anyArg
import de.solidblocks.cloud.controller.testsupport.capture
import de.solidblocks.cloud.controller.testsupport.eqArg
import de.solidblocks.cloud.controller.testsupport.stubRegistration
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.keycloak.KeycloakManager
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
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
        fun `registerActive stamps tenant and user metadata onto the keycloak group and user`() {
            val name = randomName("tenant")
            val email = "$name@example.com"
            val sub = keycloakManager.stubRegistration()

            registrationService.registerActive(name, email, "password")

            val tenant = tenantService.getByName(TenantName(name), adminPermissions())!!
            val user = userService.getBySub(sub)!!

            val userAttributes = attributesCaptor()
            verify(keycloakManager).createActiveUser(eqArg(name), eqArg(email), eqArg("password"), capture(userAttributes))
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
    }
