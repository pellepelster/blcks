package de.solidblocks.cloud.controller.tenant.register

import de.solidblocks.base.BaseConstants
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.keycloak.KeycloakManager
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.util.UUID

/**
 * Mockito's `any()`/`capture()` return null, which Kotlin's call-site intrinsics reject
 * for non-null parameters; routing them through a Kotlin-typed helper skips the check.
 */
@Suppress("UNCHECKED_CAST")
private fun <T> anyArg(): T {
    ArgumentMatchers.any<T>()
    return null as T
}

@Suppress("UNCHECKED_CAST")
private fun <T> capture(captor: ArgumentCaptor<T>): T {
    captor.capture()
    return null as T
}

@Suppress("UNCHECKED_CAST")
private fun <T> eqArg(value: T): T {
    ArgumentMatchers.eq(value)
    return null as T
}

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
)
@DisableJobs
@ExtendWith(ModelTestbedExtension::class)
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
            val sub = UUID.randomUUID().toString()
            `when`(keycloakManager.createUser(anyArg(), anyArg(), anyArg())).thenReturn(sub)
            `when`(keycloakManager.createGroup(anyArg(), anyArg())).thenReturn(UUID.randomUUID().toString())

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
            val sub = UUID.randomUUID().toString()
            `when`(keycloakManager.createActiveUser(anyArg(), anyArg(), anyArg(), anyArg())).thenReturn(sub)
            `when`(keycloakManager.createGroup(anyArg(), anyArg())).thenReturn(UUID.randomUUID().toString())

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
    }
