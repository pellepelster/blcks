package de.solidblocks.backend.seed

import de.solidblocks.backend.keycloak.KeycloakUserService
import de.solidblocks.model.UserRepository
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/**
 * Seeds a ready-to-use local test user (tenant1 / password1) on startup so the
 * login flow can be exercised without going through registration. Enabled only
 * when BLCKS_TEST=true; never active in real environments.
 */
@Component
@ConditionalOnProperty(name = ["blcks.test"], havingValue = "true")
class TestUserSeeder(
    private val keycloakUserService: KeycloakUserService,
    private val userRepository: UserRepository,
) {
    private val logger = LoggerFactory.getLogger(javaClass)

    @EventListener(ApplicationReadyEvent::class)
    fun seed() {
        try {
            val sub = keycloakUserService.createActiveUser(USERNAME, EMAIL, PASSWORD)
            if (!userRepository.hasUser(USERNAME) && !userRepository.hasUserBySub(sub)) {
                userRepository.addUser(USERNAME, sub)
            }
            logger.info("Seeded local test user '{}' (BLCKS_TEST=true)", USERNAME)
        } catch (exception: Exception) {
            logger.error("Failed to seed local test user '{}'", USERNAME, exception)
        }
    }

    companion object {
        private const val USERNAME = "tenant1"
        private const val PASSWORD = "password1"
        private const val EMAIL = "tenant1@blcks.local"
    }
}
