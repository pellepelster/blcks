package de.solidblocks.keycloak

import dasniko.testcontainers.keycloak.KeycloakContainer
import de.solidblocks.base.ErrorCodes
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotBeBlank
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.keycloak.OAuth2Constants
import org.keycloak.admin.client.Keycloak
import org.keycloak.admin.client.KeycloakBuilder
import org.keycloak.representations.idm.RealmRepresentation

class KeycloakManagerIntegrationTest {
    private lateinit var adminClient: Keycloak
    private lateinit var service: KeycloakManager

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
                serverUrl = KEYCLOAK.authServerUrl,
                realm = REALM,
                clientId = "blcks-frontend",
                appRedirectUri = "http://localhost:4200",
                admin =
                    KeycloakProperties.Admin(
                        "master",
                        "admin-cli",
                        KEYCLOAK.adminUsername,
                        KEYCLOAK.adminPassword,
                    ),
            )

        service = KeycloakManager(adminClient, properties)
    }

    @AfterEach
    fun tearDown() {
        adminClient.realm(REALM).remove()
        adminClient.close()
    }

    @Test
    fun `createUser creates an enabled user without a password and logs in by email`() {
        val sub = service.createUser("foo-bar", "foo@bar.com")

        sub.shouldNotBeBlank()

        val user =
            adminClient
                .realm(REALM)
                .users()
                .get(sub)
                .toRepresentation()
        user.id shouldBe sub
        user.username shouldBe "foo@bar.com"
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
    fun `createUser throws when a user with the same email already exists`() {
        service.createUser("foo-bar", "foo@bar.com")

        val exception =
            shouldThrow<UserAlreadyExistsException> {
                service.createUser("other-name", "foo@bar.com")
            }
        exception.message shouldNotContain "foo@bar.com"
    }

    @Test
    fun `createGroup creates a group and findGroupId returns its id`() {
        val groupId = service.createGroup("acme")

        groupId.shouldNotBeBlank()
        service.findGroupId("acme") shouldBe groupId
        service.findGroupId("missing").shouldBeNull()
    }

    @Test
    fun `createGroup throws when the group already exists`() {
        service.createGroup("acme")

        shouldThrow<TenantAlreadyExistsException> {
            service.createGroup("acme")
        }
    }

    @Test
    fun `addUserToGroup makes the user a member of the group`() {
        val sub = service.createUser("acme-user", "user@acme.com")
        val groupId = service.createGroup("acme")

        service.addUserToGroup(sub, groupId)

        val groups =
            adminClient
                .realm(REALM)
                .users()
                .get(sub)
                .groups()
        groups.map { it.name } shouldContain "acme"
    }

    @Test
    fun `validateEmail flags a blank email`() {
        service.validateEmail("").map { it.code } shouldContain ErrorCodes.MISSING_EMAIL
    }

    @Test
    fun `validateEmail flags a malformed email`() {
        service.validateEmail("not-an-email").map { it.code } shouldContain ErrorCodes.INVALID_EMAIL
    }

    @Test
    fun `validateEmail accepts a valid email`() {
        service.validateEmail("user@example.com").shouldBeEmpty()
    }

    @Test
    fun `validateNameAvailability is empty when the name is free`() {
        service.validateNameAvailability("free-name").shouldBeEmpty()
    }

    @Test
    fun `validateNameAvailability reports NAME_TAKEN for a taken group name`() {
        service.createGroup("taken-name")

        service.validateNameAvailability("taken-name").map { it.code } shouldContain ErrorCodes.NAME_TAKEN
    }

    @Test
    fun `validateEmailAvailability is empty when the email is free`() {
        service.validateEmailAvailability("free@example.com").shouldBeEmpty()
    }

    @Test
    fun `validateEmailAvailability reports USER_EXISTS for a taken email`() {
        service.createUser("someone", "taken@example.com")

        service.validateEmailAvailability("taken@example.com").map { it.code } shouldContain ErrorCodes.USER_EXISTS
    }

    @Test
    fun `sendAccountExistsEmail sends nothing to an address without an account`() {
        service.sendAccountExistsEmail("nobody@example.com") shouldBe false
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
