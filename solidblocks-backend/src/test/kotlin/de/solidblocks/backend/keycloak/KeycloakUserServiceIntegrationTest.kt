package de.solidblocks.backend.keycloak

import dasniko.testcontainers.keycloak.KeycloakContainer
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotBeBlank
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.keycloak.OAuth2Constants
import org.keycloak.admin.client.Keycloak
import org.keycloak.admin.client.KeycloakBuilder
import org.keycloak.representations.idm.RealmRepresentation

class KeycloakUserServiceIntegrationTest {
    private lateinit var adminClient: Keycloak
    private lateinit var service: KeycloakUserService

    @BeforeEach
    fun setUp() {
        adminClient =
            KeycloakBuilder
                .builder()
                .serverUrl(KEYCLOAK.authServerUrl)
                .realm("master")
                .clientId("admin-cli")
                .grantType(OAuth2Constants.PASSWORD)
                .username(KEYCLOAK.adminUsername)
                .password(KEYCLOAK.adminPassword)
                .build()

        createRealm()

        val properties =
            KeycloakProperties(
                KEYCLOAK.authServerUrl,
                REALM,
                "blcks-frontend",
                "http://localhost:4200",
                KeycloakProperties.Admin(
                    "master",
                    "admin-cli",
                    KEYCLOAK.adminUsername,
                    KEYCLOAK.adminPassword,
                ),
            )

        service = KeycloakUserService(adminClient, properties)
    }

    @AfterEach
    fun tearDown() {
        adminClient.realm(REALM).remove()
        adminClient.close()
    }

    @Test
    fun `createUser creates an enabled user without a password`() {
        val sub = service.createUser("foo-bar", "foo@bar.com")

        sub.shouldNotBeBlank()

        val users = adminClient.realm(REALM).users().search("foo-bar")
        users shouldHaveSize 1
        val user = users[0]
        user.id shouldBe sub
        user.email shouldBe "foo@bar.com"
        user.isEnabled shouldBe true
        user.isEmailVerified shouldBe false
        user.requiredActions shouldContain "UPDATE_PASSWORD"

        // No password credential was set; the user completes it via email.
        val credentials =
            adminClient
                .realm(REALM)
                .users()
                .get(sub)
                .credentials()
        credentials.shouldBeEmpty()
    }

    @Test
    fun `createActiveUser creates an enabled user with a password`() {
        val sub = service.createActiveUser("tenant1", "tenant1@blcks.local", "password1")

        sub.shouldNotBeBlank()

        val user =
            adminClient
                .realm(REALM)
                .users()
                .get(sub)
                .toRepresentation()
        user.email shouldBe "tenant1@blcks.local"
        user.isEnabled shouldBe true
        user.isEmailVerified shouldBe true
        user.requiredActions.shouldBeEmpty()

        val credentials =
            adminClient
                .realm(REALM)
                .users()
                .get(sub)
                .credentials()
        credentials shouldHaveSize 1
        credentials[0].type shouldBe "password"
    }

    @Test
    fun `createActiveUser returns the existing id when the user already exists`() {
        val first = service.createActiveUser("tenant1", "tenant1@blcks.local", "password1")
        val second = service.createActiveUser("tenant1", "tenant1@blcks.local", "password1")

        second shouldBe first
    }

    @Test
    fun `createUser throws when the user already exists`() {
        service.createUser("foo-bar", "foo@bar.com")

        shouldThrow<UserAlreadyExistsException> {
            service.createUser("foo-bar", "other@bar.com")
        }
    }

    private fun createRealm() {
        val realm =
            RealmRepresentation().apply {
                realm = REALM
                isEnabled = true
            }
        adminClient.realms().create(realm)
    }

    companion object {
        private const val REALM = "blcks"

        @JvmStatic
        val KEYCLOAK = KeycloakContainer("quay.io/keycloak/keycloak:26.4")

        @BeforeAll
        @JvmStatic
        fun startKeycloak() {
            KEYCLOAK.start()
        }

        @AfterAll
        @JvmStatic
        fun stopKeycloak() {
            KEYCLOAK.stop()
        }
    }
}
