package de.solidblocks.cloud.backend.security

import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException
import java.time.Instant
import java.util.UUID

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
        SolidblocksJwtAuthenticationConverter::class,
    ],
)
@ExtendWith(ModelTestbedExtension::class)
class SolidblocksJwtAuthenticationConverterTest
    @Autowired
    constructor(
        private val converter: SolidblocksJwtAuthenticationConverter,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
    ) {
        private fun jwt(
            groups: List<String>,
            subject: String = "sub",
        ) = Jwt
            .withTokenValue("token")
            .header("alg", "none")
            .subject(subject)
            .claim("email", "user@example.com")
            .claim("groups", groups)
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(60))
            .build()

        /** A tenant with one user, the way registration leaves it: a group here and a row there. */
        private fun provisionTenant(subject: String): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, subject)
            return tenantService.getByName(TenantName(name), adminPermissions())!!
        }

        @Test
        fun `resolves the principal's tenant id from the group`() {
            val subject = UUID.randomUUID().toString()
            val tenant = provisionTenant(subject)

            val principal =
                converter.convert(jwt(listOf("/${tenant.name.name}"), subject)).principal as SolidblocksJwtPrincipal

            principal.tenant shouldBe tenant.id
            principal.tenantName shouldBe tenant.name
        }

        @Test
        fun `rejects a token whose tenant does not exist`() {
            shouldThrow<InvalidBearerTokenException> {
                converter.convert(jwt(listOf("/does-not-exist")))
            }
        }

        @Test
        fun `rejects a token with ambiguous group membership`() {
            shouldThrow<InvalidBearerTokenException> {
                converter.convert(jwt(listOf("/acme", "/globex")))
            }
        }

        @Test
        fun `rejects a token for a subject this side has never seen`() {
            // a keycloak user put into the group by hand has no row here, and the row is
            // what says they are a member of the tenant
            val tenant = provisionTenant(UUID.randomUUID().toString())

            shouldThrow<InvalidBearerTokenException> {
                converter.convert(jwt(listOf("/${tenant.name.name}"), UUID.randomUUID().toString()))
            }
        }

        @Test
        fun `rejects a token naming a tenant its user does not belong to`() {
            // the group is what a keycloak-side move would change, so a token can name a
            // tenant the user was never registered for - it must not read that tenant
            val subject = UUID.randomUUID().toString()
            provisionTenant(subject)
            val other = provisionTenant(UUID.randomUUID().toString())

            shouldThrow<InvalidBearerTokenException> {
                converter.convert(jwt(listOf("/${other.name.name}"), subject))
            }
        }
    }
