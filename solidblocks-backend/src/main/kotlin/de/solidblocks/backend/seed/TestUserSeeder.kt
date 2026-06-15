package de.solidblocks.backend.seed

import de.solidblocks.backend.keycloak.KeycloakManager
import de.solidblocks.backend.register.TenantProvisioner
import de.solidblocks.backend.user.UserService
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/**
 * Seeds a ready-to-use local test user on startup so the login flow can be
 * exercised without going through registration. The user logs in by email
 * (tenant1@blcks.local / password1) and, like a real registration, owns a tenant
 * group `tenant1` plus a matching tenant and default environment. Enabled only
 * when BLCKS_TEST=true; never active in real environments.
 */
@Component
@ConditionalOnProperty(name = ["blcks.test"], havingValue = "true")
class TestUserSeeder(
    private val keycloakManager: KeycloakManager,
    private val userService: UserService,
    private val tenantProvisioner: TenantProvisioner,
) {
    private val logger = LoggerFactory.getLogger(javaClass)

    @EventListener(ApplicationReadyEvent::class)
    fun seed() {
        try {
            val sub = keycloakManager.createActiveUser(NAME, EMAIL, PASSWORD)

            val groupId = keycloakManager.findGroupId(NAME) ?: keycloakManager.createGroup(NAME)
            keycloakManager.addUserToGroup(sub, groupId)

            if (!userService.hasUser(NAME) && !userService.hasUserBySub(sub)) {
                tenantProvisioner.provision(NAME, sub)
            }
            logger.info("Seeded local test user '{}' (BLCKS_TEST=true)", EMAIL)
        } catch (exception: Exception) {
            logger.error("Failed to seed local test user '{}'", EMAIL, exception)
        }
    }

    companion object {
        private const val NAME = "tenant1"
        private const val PASSWORD = "password1"
        private const val EMAIL = "tenant1@blcks.local"
    }
}
